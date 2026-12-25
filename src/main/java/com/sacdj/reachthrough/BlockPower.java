package com.sacdj.reachthrough;

import meteordevelopment.meteorclient.events.packets.PacketEvent;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.world.level.block.state.BlockState;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The breaking power each block needs, learned as you mine (any way of mining): when you start breaking a block your
 * Break Power (the number before ☀ in the tab list) is noted. If it breaks, that power was enough; if you keep at it
 * for a while and the server shows no progress at all, it wasn't. Saved to mining-master/block-power.txt.
 */
public final class BlockPower {
    private static final Path FILE = FabricLoader.getInstance().getGameDir().resolve("mining-master").resolve("block-power.txt");
    private static final Pattern POWER = Pattern.compile("([0-9][0-9.,]*)\\s*\\u2600");
    private static final int FAIL_TICKS = 60;

    /** What's known for a block: the highest power that couldn't break it, and the lowest that did (NaN = none). */
    public static final class Need {
        public double failedAt = Double.NaN, brokeAt = Double.NaN;
    }

    private static final Map<String, Need> needs = new HashMap<>();
    private static boolean loaded, dirty;
    private static long savedAt;

    // the block being broken right now
    private static BlockPos tryPos;
    private static String tryBlock;
    private static double tryPower = Double.NaN;
    private static long tryStart;
    private static boolean tryProgress;

    private BlockPower() {}

    /** Your Break Power from the tab list (the number before ☀), or NaN if it isn't shown. */
    public static double current() {
        Matcher m = POWER.matcher(ServerInfo.tabHeader + "\n" + ServerInfo.tabFooter);
        if (!m.find()) return Double.NaN;
        try {
            return Double.parseDouble(m.group(1).replace(",", ""));
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    public static Need need(String block) {
        load();
        return needs.get(block);
    }

    /** True when it's known your power is too low for this block: it failed at your power or more, and never broke at it. */
    public static boolean tooWeak(BlockState st) {
        double p = current();
        if (Double.isNaN(p) || st == null || st.isAir()) return false;
        Need n = need(BlockDrops.blockId(st));
        if (n == null || Double.isNaN(n.failedAt) || p > n.failedAt) return false;
        return Double.isNaN(n.brokeAt) || p < n.brokeAt;
    }

    /** "needs more than 4" / "4 or less is enough" / "needs 5-7", or null if nothing is known. */
    public static String describe(String block) {
        Need n = need(block);
        if (n == null) return null;
        boolean f = !Double.isNaN(n.failedAt), b = !Double.isNaN(n.brokeAt);
        if (f && b) return n.brokeAt - n.failedAt <= 1 ? "needs " + fmt(n.brokeAt) : "needs " + fmt(n.failedAt) + "+ (broke at " + fmt(n.brokeAt) + ")";
        if (f) return "needs more than " + fmt(n.failedAt);
        if (b) return fmt(n.brokeAt) + " is enough";
        return null;
    }

    private static String fmt(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
    }

    // ---- learning

    /** Every packet you send: a break started or stopped. */
    public static void onSend(PacketEvent.Send e) {
        if (!(e.packet instanceof ServerboundPlayerActionPacket p)) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        switch (p.getAction()) {
            case START_DESTROY_BLOCK -> {
                if (p.getPos().equals(tryPos)) return;
                BlockState st = mc.level.getBlockState(p.getPos());
                if (st.isAir()) return;
                tryPos = p.getPos().immutable();
                tryBlock = BlockDrops.blockId(st);
                tryPower = current();
                tryStart = ActivationWatchdog.tick;
                tryProgress = false;
            }
            case ABORT_DESTROY_BLOCK -> { if (p.getPos().equals(tryPos)) tryPos = null; }
            default -> {}
        }
    }

    /** Every packet you get: the server's break progress on the block you're breaking. */
    public static void onReceive(PacketEvent.Receive e) {
        if (e.packet instanceof ClientboundBlockDestructionPacket p && p.getPos().equals(tryPos) && p.getProgress() >= 0) tryProgress = true;
    }

    /** Every tick: did the block break (enough power), or has it shown no progress for too long (not enough)? */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (tryPos == null || mc.level == null) return;
        if (DfBreakBar.active() && DfBreakBar.progress() > 0) tryProgress = true;
        BlockState st = mc.level.getBlockState(tryPos);
        if (st.isAir() || !BlockDrops.blockId(st).equals(tryBlock)) {
            if (st.isAir() && !Double.isNaN(tryPower)) broke(tryBlock, tryPower);
            tryPos = null;
            return;
        }
        if (!tryProgress && ActivationWatchdog.tick - tryStart >= FAIL_TICKS) {
            if (!Double.isNaN(tryPower)) failed(tryBlock, tryPower);
            tryPos = null;
        }
    }

    private static void broke(String block, double power) {
        load();
        Need n = needs.computeIfAbsent(block, k -> new Need());
        if (Double.isNaN(n.brokeAt) || power < n.brokeAt) { n.brokeAt = power; dirty = true; }
        if (!Double.isNaN(n.failedAt) && n.failedAt >= power) { n.failedAt = Double.NaN; dirty = true; } // a wrong reading
        maybeSave();
    }

    private static void failed(String block, double power) {
        load();
        Need n = needs.computeIfAbsent(block, k -> new Need());
        if (!Double.isNaN(n.brokeAt) && power >= n.brokeAt) return; // it broke at this power before: something else stopped it
        if (Double.isNaN(n.failedAt) || power > n.failedAt) {
            n.failedAt = power;
            dirty = true;
            org.slf4j.LoggerFactory.getLogger("Mining Master").info("Block Power: {} didn't break at power {}", block, fmt(power));
        }
        maybeSave();
    }

    public static void forget(String block) {
        load();
        if (block == null) needs.clear(); else needs.remove(block);
        dirty = true;
        savedAt = 0;
        maybeSave();
    }

    private static void load() {
        if (loaded) return;
        loaded = true;
        try {
            if (!Files.exists(FILE)) return;
            for (String l : Files.readAllLines(FILE, StandardCharsets.UTF_8)) {
                if (l.isBlank() || l.startsWith("#")) continue;
                String[] f = l.split("\\|", -1);
                if (f.length < 3) continue;
                Need n = new Need();
                try {
                    if (!f[1].isEmpty()) n.failedAt = Double.parseDouble(f[1]);
                    if (!f[2].isEmpty()) n.brokeAt = Double.parseDouble(f[2]);
                } catch (NumberFormatException ignored) {}
                needs.put(f[0], n);
            }
        } catch (Exception ignored) {}
    }

    private static void maybeSave() {
        if (!dirty || System.currentTimeMillis() - savedAt < 5_000) return;
        savedAt = System.currentTimeMillis();
        dirty = false;
        List<String> out = new ArrayList<>();
        out.add("# Block Power, learned as you mine: block|highest power that couldn't break it|lowest power that did");
        new java.util.TreeMap<>(needs).forEach((b, n) -> out.add(b + "|" + (Double.isNaN(n.failedAt) ? "" : fmt(n.failedAt)) + "|" + (Double.isNaN(n.brokeAt) ? "" : fmt(n.brokeAt))));
        try {
            Files.createDirectories(FILE.getParent());
            Files.write(FILE, out, StandardCharsets.UTF_8);
        } catch (Exception ignored) {}
    }
}
