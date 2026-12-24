package com.sacdj.reachthrough;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Tier upgrades (hypercube:enhanced = how many a tool has had): each tier is reached with an item, e.g. a Mana
 * Catalyst for the first. Learned as you go: when a tool you carry shows a higher tier than before and an item was
 * used up just before (one fewer of it within the last minute), that item is what the tier costs. Saved to
 * mining-master/enhance.txt; Item Info's enhance-items setting wins over what's learned.
 */
public final class Enhancements {
    private Enhancements() {}

    private static final Path FILE = FabricLoader.getInstance().getGameDir().resolve("mining-master").resolve("enhance.txt");
    /** tier -> item name. */
    private static final Map<Integer, String> learned = new TreeMap<>();
    private static boolean loaded;

    /** hypercube:id -> highest tier seen on it. */
    private static final Map<String, Integer> tiers = new HashMap<>();
    /** Item counts last tick, and when each item last went down by one. */
    private static Map<String, Integer> lastCounts = new HashMap<>();
    private static final Map<String, Long> usedAt = new HashMap<>();
    private static int tick;

    /** A tool's tier upgrades (0 if none). */
    public static int tier(ItemStack st) {
        if (st == null || st.isEmpty()) return 0;
        CustomData data = st.get(DataComponents.CUSTOM_DATA);
        if (data == null || data.isEmpty()) return 0;
        return (int) Math.round(data.copyTag().getCompoundOrEmpty("PublicBukkitValues").getDoubleOr("hypercube:enhanced", 0));
    }

    /** The item a tier costs: the rules first ("1 = Mana Catalyst"), then what was learned; null if not known. */
    public static String itemFor(int tier, List<String> rules) {
        for (String r : rules) {
            int eq = r.indexOf('=');
            if (eq <= 0) continue;
            try {
                if (Integer.parseInt(r.substring(0, eq).trim()) == tier && !r.substring(eq + 1).isBlank()) return r.substring(eq + 1).trim();
            } catch (NumberFormatException ignored) {}
        }
        load();
        return learned.get(tier);
    }

    /** Every few ticks (ActivationWatchdog): notice items used up and tiers going up. */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || ++tick % 5 != 0) return;
        long now = System.currentTimeMillis();
        var inv = mc.player.getInventory();
        Map<String, Integer> counts = new HashMap<>();
        List<ItemStack> tools = new ArrayList<>();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (st.isEmpty()) continue;
            String n = st.getHoverName().getString().strip();
            if (!n.isEmpty()) counts.merge(n, st.getCount(), Integer::sum);
            if (tier(st) > 0 || !ItemIds.id(st).isEmpty()) tools.add(st);
        }
        ItemStack carried = mc.player.containerMenu == null ? ItemStack.EMPTY : mc.player.containerMenu.getCarried();
        if (!carried.isEmpty()) counts.merge(carried.getHoverName().getString().strip(), carried.getCount(), Integer::sum);
        for (var e : lastCounts.entrySet()) {
            int was = e.getValue(), is = counts.getOrDefault(e.getKey(), 0);
            if (is == was - 1) usedAt.put(e.getKey(), now);
        }
        lastCounts = counts;
        usedAt.values().removeIf(t -> now - t > 60_000);
        for (ItemStack st : tools) {
            String id = ItemIds.id(st);
            if (id.isEmpty()) continue;
            int t = tier(st);
            Integer before = tiers.put(id, Math.max(t, tiers.getOrDefault(id, 0)));
            if (before == null || t != before + 1) continue;
            // went up one tier: the item used up most recently (not the tool itself) paid for it
            String name = st.getHoverName().getString().strip(), best = null;
            long bestAt = 0;
            for (var u : usedAt.entrySet()) if (!u.getKey().equals(name) && u.getValue() > bestAt) { best = u.getKey(); bestAt = u.getValue(); }
            if (best == null) continue;
            load();
            if (best.equals(learned.get(t))) continue;
            learned.put(t, best);
            save();
            org.slf4j.LoggerFactory.getLogger("Mining Master").info("Enhancements: {} went to tier {} using {}", name, t, best);
        }
    }

    private static void load() {
        if (loaded) return;
        loaded = true;
        try {
            if (!Files.exists(FILE)) return;
            for (String l : Files.readAllLines(FILE, StandardCharsets.UTF_8)) {
                if (l.isBlank() || l.startsWith("#")) continue;
                int eq = l.indexOf('=');
                if (eq <= 0) continue;
                try { learned.put(Integer.parseInt(l.substring(0, eq).trim()), l.substring(eq + 1).trim()); } catch (NumberFormatException ignored) {}
            }
        } catch (Exception ignored) {}
    }

    private static void save() {
        List<String> out = new ArrayList<>();
        out.add("# Tier upgrades learned in game: tier = the item it used up");
        for (var e : learned.entrySet()) out.add(e.getKey() + " = " + e.getValue());
        try {
            Files.createDirectories(FILE.getParent());
            Files.write(FILE, out, StandardCharsets.UTF_8);
        } catch (Exception ignored) {}
    }
}
