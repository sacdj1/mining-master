package com.sacdj.reachthrough;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Enchant costs, learned from the enchanting table's "&lt;Name&gt; Enchant" menus: slot 4 is the enchant's book (its lore
 * says "Max Level: N"), slot 20 the tool being enchanted, and the row under it (slots 27-35) the materials the next
 * level costs. So opening the menu with a tool at level L teaches the cost of level L+1 (level 1 if the tool doesn't
 * have it yet). Saved to mining-master/enchants.txt; used by enchant goals (.goal enchant).
 */
public final class Enchants {
    private Enchants() {}

    private static final Path FILE = FabricLoader.getInstance().getGameDir().resolve("mining-master").resolve("enchants.txt");
    private static final Pattern TITLE = Pattern.compile("(?i)^(.+?) enchant$");
    private static final Pattern MAX = Pattern.compile("(?i)max level:\\s*(\\d+)");
    private static final int BOOK = 4, TOOL = 20, COST_FROM = 27, COST_TO = 35;

    /** enchant key -> level -> material name -> amount. */
    private static final Map<String, Map<Integer, Map<String, Integer>>> costs = new LinkedHashMap<>();
    private static final Map<String, Integer> maxLevel = new LinkedHashMap<>();
    private static final Map<String, String> names = new LinkedHashMap<>();
    private static boolean loaded;
    private static Object lastScreen, learnedScreen;
    private static long openedAt;

    /** "Abundance" / "abundance" / "silk touch" -> "abundance" / "silk_touch" (the id used in the item data). */
    public static String key(String name) {
        return name.trim().toLowerCase(Locale.ROOT).replace(' ', '_');
    }

    public static String name(String enchant) {
        load();
        String n = names.get(key(enchant));
        if (n != null) return n;
        String k = key(enchant).replace('_', ' ');
        return k.isEmpty() ? k : Character.toUpperCase(k.charAt(0)) + k.substring(1);
    }

    /** Every enchant whose menu has been seen. */
    public static List<String> known() {
        load();
        return new ArrayList<>(names.values());
    }

    /** The highest level known for the enchant, or 0 if not known. */
    public static int maxLevel(String enchant) {
        load();
        return maxLevel.getOrDefault(key(enchant), 0);
    }

    /** The materials a level costs, or null if that level's cost hasn't been seen yet. */
    public static Map<String, Integer> cost(String enchant, int level) {
        load();
        Map<Integer, Map<String, Integer>> m = costs.get(key(enchant));
        return m == null ? null : m.get(level);
    }

    /** An item's level of this enchant (hypercube:enchants "fortune:6,festive:3"), 0 if it doesn't have it. */
    public static int level(ItemStack st, String enchant) {
        if (st == null || st.isEmpty()) return 0;
        CustomData data = st.get(DataComponents.CUSTOM_DATA);
        if (data == null || data.isEmpty()) return 0;
        String all = data.copyTag().getCompoundOrEmpty("PublicBukkitValues").getStringOr("hypercube:enchants", "");
        String k = key(enchant);
        for (String e : all.split(",")) {
            String[] kv = e.split(":");
            if (kv.length >= 2 && kv[0].trim().equalsIgnoreCase(k)) {
                try { return Integer.parseInt(kv[1].trim()); } catch (NumberFormatException ignored) {}
            }
        }
        return 0;
    }

    /** The highest level of the enchant on anything you carry. */
    public static int bestCarried(String enchant) {
        var p = Minecraft.getInstance().player;
        if (p == null) return 0;
        int best = 0;
        var inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) best = Math.max(best, level(inv.getItem(i), enchant));
        return best;
    }

    // ---- learning

    /** Every tick (ActivationWatchdog): an enchant menu that has filled in teaches its next level's cost. */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !(mc.gui.screen() instanceof AbstractContainerScreen<?> scr)) { lastScreen = null; return; }
        long now = System.currentTimeMillis();
        if (scr != lastScreen) { lastScreen = scr; openedAt = now; }
        if (now - openedAt < 300 || scr == learnedScreen) return;
        Matcher t = TITLE.matcher(plain(scr.getTitle().getString()));
        if (!t.find()) return;
        var slots = scr.getMenu().slots;
        if (slots.size() <= COST_TO) return;
        ItemStack book = slots.get(BOOK).getItem();
        if (!book.is(Items.ENCHANTED_BOOK)) return; // not filled in yet (or not an enchant menu)
        String name = book.getHoverName().getString().strip();
        if (name.isEmpty()) name = t.group(1).strip();
        ItemStack tool = slots.get(TOOL).getItem();
        if (tool.isEmpty()) return;
        Map<String, Integer> cost = new LinkedHashMap<>();
        for (int i = COST_FROM; i <= COST_TO; i++) {
            ItemStack st = slots.get(i).getItem();
            if (com.sacdj.reachthrough.modules.SavedRecipes.filler(st)) continue;
            String n = st.getHoverName().getString().strip();
            if (!n.isEmpty()) cost.merge(n, st.getCount(), Integer::sum);
        }
        learnedScreen = scr;
        if (cost.isEmpty()) return; // at max level there's nothing to pay
        load();
        String k = key(name);
        names.put(k, name);
        int max = 0;
        ItemLore lore = book.get(DataComponents.LORE);
        if (lore != null) for (Component l : lore.lines()) {
            Matcher m = MAX.matcher(l.getString());
            if (m.find()) max = Integer.parseInt(m.group(1));
        }
        if (max > 0) maxLevel.put(k, max);
        int next = level(tool, name) + 1;
        Map<String, Integer> old = costs.computeIfAbsent(k, x -> new LinkedHashMap<>()).put(next, cost);
        if (!cost.equals(old)) {
            org.slf4j.LoggerFactory.getLogger("Mining Master").info("Enchants: {} {} costs {}", name, next, cost);
            save();
        }
    }

    // ---- file: enchant|Name|max  and  cost|Name|level|Material*N|Material*N...

    private static void load() {
        if (loaded) return;
        loaded = true;
        try {
            if (!Files.exists(FILE)) return;
            for (String l : Files.readAllLines(FILE, StandardCharsets.UTF_8)) {
                if (l.isBlank() || l.startsWith("#")) continue;
                String[] f = l.split("\\|", -1);
                try {
                    if (f[0].equals("enchant") && f.length >= 3) {
                        names.put(key(f[1]), f[1].trim());
                        int max = Integer.parseInt(f[2].trim());
                        if (max > 0) maxLevel.put(key(f[1]), max);
                    } else if (f[0].equals("cost") && f.length >= 4) {
                        Map<String, Integer> c = new LinkedHashMap<>();
                        for (int i = 3; i < f.length; i++) {
                            if (f[i].isBlank()) continue;
                            int star = f[i].lastIndexOf('*');
                            if (star > 0) c.merge(f[i].substring(0, star).trim(), Integer.parseInt(f[i].substring(star + 1).trim()), Integer::sum);
                            else c.merge(f[i].trim(), 1, Integer::sum);
                        }
                        names.putIfAbsent(key(f[1]), f[1].trim());
                        costs.computeIfAbsent(key(f[1]), x -> new LinkedHashMap<>()).put(Integer.parseInt(f[2].trim()), c);
                    }
                } catch (NumberFormatException ignored) {}
            }
        } catch (Exception ignored) {}
    }

    private static void save() {
        List<String> out = new ArrayList<>();
        out.add("# Enchant costs learned from the enchanting table: enchant|Name|max level, cost|Name|level|Material*N|...");
        for (var e : names.entrySet()) {
            out.add("enchant|" + e.getValue() + "|" + maxLevel.getOrDefault(e.getKey(), 0));
            Map<Integer, Map<String, Integer>> m = costs.get(e.getKey());
            if (m == null) continue;
            for (var lv : new java.util.TreeMap<>(m).entrySet()) {
                StringBuilder sb = new StringBuilder("cost|" + e.getValue() + "|" + lv.getKey());
                for (var c : lv.getValue().entrySet()) sb.append('|').append(c.getKey().replace("|", "/")).append(c.getValue() > 1 ? "*" + c.getValue() : "");
                out.add(sb.toString());
            }
        }
        try {
            Files.createDirectories(FILE.getParent());
            Files.write(FILE, out, StandardCharsets.UTF_8);
        } catch (Exception ignored) {}
    }

    private static String plain(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) if (Character.getType(s.charAt(i)) != Character.FORMAT) sb.append(s.charAt(i));
        return sb.toString().trim();
    }
}
