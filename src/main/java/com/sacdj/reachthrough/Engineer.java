package com.sacdj.reachthrough;

import meteordevelopment.meteorclient.events.game.ReceiveMessageEvent;
import meteordevelopment.orbit.EventHandler;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Engineer (Mining Masters) upgrades the Processor (more slots) after a number of deliveries, one request at a
 * time, said in chat: "The Engineer wants: Steel Plate x2"; handing it in gets "Good stuff! ..." or "Appreciate it!
 * ..." (both just mean accepted). The sign next to him says how many deliveries are left: "Next Upgrade in: /
 * 1 Delivery" - read whenever you're near it. The last delivery = an upgrade. Remembered in
 * mining-master/engineer.properties, so the Engineer HUD knows it all after a restart. Once there's nothing left to
 * bring he only says "How's the processor treating ya?": then the Processor is fully upgraded (until he asks again).
 */
public final class Engineer {
    private static final Pattern WANT = Pattern.compile("(?i)^\\W*the engineer wants:\\s*(.+?)\\s*x\\s*(\\d+)(?:\\s*\\(\\d+\\))?\\s*$");
    /** What he says once there's nothing left to bring: the Processor is fully upgraded (for now). */
    private static final Pattern DONE = Pattern.compile("(?i)^\\W*engineer:\\s*how'?s the processor treating (ya|you)");
    private static final Pattern ACCEPTED = Pattern.compile("(?i)^\\W*engineer:\\s*(good stuff|appreciate it)");
    /** The sign's text, lines joined: "Next Upgrade in: 3 Deliveries". */
    private static final Pattern SIGN = Pattern.compile("(?i)next\\s+upgrade\\s+in:?\\s*(\\d+)\\s*deliver");
    private static final Path FILE = FabricLoader.getInstance().getGameDir().resolve("mining-master").resolve("engineer.properties");
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("Mining Master");

    /** What he wants now (null = nothing known), when he asked; handed in since the last upgrade; upgrades seen. */
    public static String want;
    public static int wantCount;
    public static long wantAt, upgradedAt;
    public static final List<String> delivered = new ArrayList<>();
    public static int upgrades;
    /** Deliveries left before the next upgrade (-1 = not known: walk past the sign), and when the sign was read. */
    public static int left = -1;
    /** He has nothing more to ask for ("How's the processor treating ya?"): until he asks for something again. */
    public static boolean done;
    public static long signAt;
    private int ticks;
    private static boolean loaded;

    @EventHandler
    private void onChat(ReceiveMessageEvent event) {
        if (event.getMessage() == null) return;
        String s = event.getMessage().getString().replaceAll("\\p{Cf}", "").strip();
        if (!s.toLowerCase(java.util.Locale.ROOT).contains("engineer")) return;
        load();
        Matcher m = WANT.matcher(s);
        if (m.find()) {
            String item = m.group(1).strip();
            int n = Integer.parseInt(m.group(2));
            if (!item.equalsIgnoreCase(want) || n != wantCount || done) {
                done = false;
                want = item;
                wantCount = n;
                wantAt = System.currentTimeMillis();
                LOG.info("Engineer: wants {} x{}", item, n);
                save();
            }
            return;
        }
        if (DONE.matcher(s).find()) {
            if (!done) {
                if (want != null) upgraded(); // the last request was handed in while we weren't looking
                want = null;
                wantCount = 0;
                left = 0;
                done = true;
                LOG.info("Engineer: nothing more to bring, the processor is fully upgraded");
                save();
            }
            return;
        }
        if (ACCEPTED.matcher(s).find()) {
            if (want != null) delivered.add(want + " ×" + wantCount);
            want = null;
            wantCount = 0;
            if (left > 0 && --left == 0) upgraded(); // that was the last delivery
            save();
        }
    }

    private static void upgraded() {
        upgrades++;
        upgradedAt = System.currentTimeMillis();
        delivered.clear();
        left = -1; // the new count is on the sign
        LOG.info("Engineer: processor upgraded");
    }

    /** Once a second: the sign near the Engineer, if you're close to it. */
    @EventHandler
    private void onTick(meteordevelopment.meteorclient.events.world.TickEvent.Post event) {
        if (++ticks % 20 != 0) return;
        var mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !ServerInfo.onPlot()) return;
        load();
        net.minecraft.core.BlockPos c = mc.player.blockPosition();
        int r = 6;
        for (net.minecraft.core.BlockPos pos : net.minecraft.core.BlockPos.betweenClosed(c.offset(-r, -r, -r), c.offset(r, r, r))) {
            if (!(mc.level.getBlockEntity(pos) instanceof net.minecraft.world.level.block.entity.SignBlockEntity sign)) continue;
            for (var slot : net.minecraft.world.level.block.entity.SignTextSlot.values()) {
                StringBuilder sb = new StringBuilder();
                for (var line : sign.getText(slot).getMessages(false)) sb.append(line.getString()).append(' ');
                Matcher m = SIGN.matcher(sb.toString().replaceAll("\\p{Cf}", ""));
                if (!m.find()) continue;
                int n = Integer.parseInt(m.group(1));
                signAt = System.currentTimeMillis();
                if (n != left && !done) { // done: the sign may still show the old count
                    if (left >= 0 && n > left) upgraded(); // went up: an upgrade we didn't see
                    LOG.info("Engineer: sign says {} deliveries left", n);
                    left = n;
                    save();
                }
                return;
            }
        }
    }

    public static void load() {
        if (loaded) return;
        loaded = true;
        try {
            if (!Files.exists(FILE)) return;
            Properties p = new Properties();
            try (var in = Files.newInputStream(FILE)) { p.load(in); }
            want = p.getProperty("want");
            if (want != null && want.isBlank()) want = null;
            wantCount = Integer.parseInt(p.getProperty("wantCount", "0"));
            wantAt = Long.parseLong(p.getProperty("wantAt", "0"));
            upgrades = Integer.parseInt(p.getProperty("upgrades", "0"));
            upgradedAt = Long.parseLong(p.getProperty("upgradedAt", "0"));
            left = Integer.parseInt(p.getProperty("left", "-1"));
            signAt = Long.parseLong(p.getProperty("signAt", "0"));
            done = Boolean.parseBoolean(p.getProperty("done", "false"));
            delivered.clear();
            for (String d : p.getProperty("delivered", "").split(";")) if (!d.isBlank()) delivered.add(d.strip());
        } catch (Exception e) {
            LOG.warn("Engineer: couldn't read {}: {}", FILE, e.toString());
        }
    }

    private static void save() {
        try {
            Properties p = new Properties();
            p.setProperty("want", want == null ? "" : want);
            p.setProperty("wantCount", "" + wantCount);
            p.setProperty("wantAt", "" + wantAt);
            p.setProperty("upgrades", "" + upgrades);
            p.setProperty("upgradedAt", "" + upgradedAt);
            p.setProperty("left", "" + left);
            p.setProperty("signAt", "" + signAt);
            p.setProperty("done", "" + done);
            p.setProperty("delivered", String.join(";", delivered));
            Files.createDirectories(FILE.getParent());
            try (var out = Files.newOutputStream(FILE)) { p.store(out, "Mining Master: the Engineer's request"); }
        } catch (Exception e) {
            LOG.warn("Engineer: couldn't save {}: {}", FILE, e.toString());
        }
    }

    /** Forget the request (.e.g. it's stale). */
    public static void clear() {
        load();
        want = null;
        wantCount = 0;
        save();
    }
}
