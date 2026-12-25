package com.sacdj.reachthrough;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What each block drops, learned as you mine: DF items that arrive in your inventory within a second of you breaking
 * a block (no menu open) count as that block's drops. If blocks of different kinds broke in that second, the items
 * can't be told apart and nothing is learned from them. Saved to mining-master/block-drops.txt.
 */
public final class BlockDrops {
    private static final Path FILE = FabricLoader.getInstance().getGameDir().resolve("mining-master").resolve("block-drops.txt");
    private static final int WINDOW = 20;

    /** How often a block drops an item, and how many in all. */
    public static final class Drop {
        public int times;
        public long amount;
    }

    /** Block id -> breaks seen. */
    private static final Map<String, Integer> breaks = new HashMap<>();
    /** Block id -> item name -> drop. */
    private static final Map<String, Map<String, Drop>> drops = new HashMap<>();
    private record Broke(String block, BlockPos pos, long tick) {}
    private static final List<Broke> recent = new ArrayList<>();
    private static final Map<String, Integer> lastCounts = new HashMap<>();
    private static boolean loaded, dirty, haveCounts;
    private static long savedAt;

    private BlockDrops() {}

    public static String blockId(BlockState st) {
        return BuiltInRegistries.BLOCK.getKey(st.getBlock()).toString();
    }

    /** You broke this block (just before it goes). */
    public static void broke(BlockPos pos, BlockState st) {
        if (st == null || st.isAir() || !st.getFluidState().isEmpty()) return;
        load();
        long now = ActivationWatchdog.tick;
        for (Broke b : recent) if (b.pos.equals(pos) && now - b.tick < WINDOW) return; // already counted (break event + block update)
        String id = blockId(st);
        recent.add(new Broke(id, pos.immutable(), now));
        breaks.merge(id, 1, Integer::sum);
        dirty = true;
    }

    /** A block near you turned into air: counted as your break if it was within your reach. */
    public static void changed(BlockPos pos, BlockState old, BlockState now) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || old == null || now == null || old.isAir() || !now.isAir()) return;
        double r = mc.player.blockInteractionRange() + 1;
        if (pos.distToCenterSqr(mc.player.getEyePosition()) > r * r) return;
        broke(pos, old);
    }

    /** Every tick: items that came in since last tick go to the block broken just before (if only one kind was). */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) { haveCounts = false; recent.clear(); return; }
        long now = ActivationWatchdog.tick;
        recent.removeIf(b -> now - b.tick > WINDOW);
        Map<String, Integer> counts = new HashMap<>();
        Map<String, ItemStack> sample = new HashMap<>();
        var inv = mc.player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (st.isEmpty() || ItemIds.id(st).isEmpty()) continue;
            String n = st.getHoverName().getString().replaceAll("\\p{Cf}", "").trim();
            counts.merge(n, st.getCount(), Integer::sum);
            sample.putIfAbsent(n, st);
        }
        boolean menu = mc.gui.screen() != null;
        if (haveCounts && !menu && !recent.isEmpty()) {
            String block = recent.getFirst().block;
            boolean one = recent.stream().allMatch(b -> b.block.equals(block));
            if (one) {
                for (var e : counts.entrySet()) {
                    int got = e.getValue() - lastCounts.getOrDefault(e.getKey(), 0);
                    if (got <= 0) continue;
                    Drop d = drops.computeIfAbsent(block, k -> new LinkedHashMap<>()).computeIfAbsent(e.getKey(), k -> new Drop());
                    d.times++;
                    d.amount += got;
                    dirty = true;
                    ItemLooks.index(sample.get(e.getKey()));
                }
            }
        }
        lastCounts.clear();
        lastCounts.putAll(counts);
        haveCounts = true;
        if (dirty && System.currentTimeMillis() - savedAt > 10_000) save();
    }

    /** Breaks seen of this block. */
    public static int breaks(String block) {
        load();
        return breaks.getOrDefault(block, 0);
    }

    /** Items seen dropping from this block, most often first. */
    public static List<Map.Entry<String, Drop>> dropsOf(String block) {
        load();
        List<Map.Entry<String, Drop>> out = new ArrayList<>(drops.getOrDefault(block, Map.of()).entrySet());
        out.sort((a, b) -> Integer.compare(b.getValue().times, a.getValue().times));
        return out;
    }

    /** Blocks this item was seen dropping from: block id -> {times it dropped, total amount, breaks of that block}. */
    public static Map<String, long[]> sourcesOf(String item) {
        load();
        Map<String, long[]> out = new LinkedHashMap<>();
        for (var e : drops.entrySet()) {
            for (var d : e.getValue().entrySet()) {
                if (!d.getKey().equalsIgnoreCase(item.trim())) continue;
                out.put(e.getKey(), new long[] {d.getValue().times, d.getValue().amount, breaks.getOrDefault(e.getKey(), 0)});
            }
        }
        return out;
    }

    public static void forget(String block) {
        load();
        if (block == null) { breaks.clear(); drops.clear(); }
        else { breaks.remove(block); drops.remove(block); }
        dirty = true;
        save();
    }

    private static void load() {
        if (loaded) return;
        loaded = true;
        try {
            if (!Files.exists(FILE)) return;
            for (String l : Files.readAllLines(FILE, StandardCharsets.UTF_8)) {
                if (l.isBlank() || l.startsWith("#")) continue;
                String[] f = l.split("\\|", -1);
                try {
                    if (f.length == 3 && f[1].equals("#breaks")) breaks.put(f[0], Integer.parseInt(f[2]));
                    else if (f.length == 4) {
                        Drop d = new Drop();
                        d.times = Integer.parseInt(f[2]);
                        d.amount = Long.parseLong(f[3]);
                        drops.computeIfAbsent(f[0], k -> new LinkedHashMap<>()).put(f[1], d);
                    }
                } catch (NumberFormatException ignored) {}
            }
        } catch (Exception ignored) {}
    }

    private static void save() {
        savedAt = System.currentTimeMillis();
        dirty = false;
        List<String> out = new ArrayList<>();
        out.add("# Block Drops, learned as you mine: block|#breaks|n and block|item|times it dropped|total amount");
        new java.util.TreeMap<>(breaks).forEach((b, n) -> {
            out.add(b + "|#breaks|" + n);
            drops.getOrDefault(b, Map.of()).forEach((i, d) -> out.add(b + "|" + i + "|" + d.times + "|" + d.amount));
        });
        drops.forEach((b, m) -> { if (!breaks.containsKey(b)) m.forEach((i, d) -> out.add(b + "|" + i + "|" + d.times + "|" + d.amount)); });
        try {
            Files.createDirectories(FILE.getParent());
            Files.write(FILE, out, StandardCharsets.UTF_8);
        } catch (Exception ignored) {}
    }
}
