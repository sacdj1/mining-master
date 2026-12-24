package com.sacdj.reachthrough;

import net.fabricmc.loader.api.FabricLoader;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * What an item is worth when it has no sell value of its own (pickaxes, armour, accessories...): the worth of what it's
 * crafted from, recipe by recipe. An upgrade's recipe has the item it upgrades in it (Steel Pickaxe takes an Iron
 * Pickaxe), so that counts too. Materials are worth their sell value.
 * <p>
 * Sell values are learned from every item seen with a {@code hypercube:value} (saved in
 * mining-master/item-values.txt, on top of a bundled starting list), recipes come from {@link Recipes}.
 */
public final class ItemWorth {
    /** total = the sum; missing = ingredients with no known value and no known recipe (so the total is a minimum). */
    public record Worth(double total, List<String> missing) {
        public boolean partial() { return !missing.isEmpty(); }
    }

    private static final Path FILE = FabricLoader.getInstance().getGameDir().resolve("mining-master").resolve("item-values.txt");
    private static final Map<String, Double> values = new TreeMap<>();
    private static final Map<String, String> names = new HashMap<>();
    private static final Map<String, Worth> cache = new HashMap<>();
    private static boolean loaded, dirty;
    private static long savedAt, clearedAt;

    private ItemWorth() {}

    private static String key(String name) {
        return name.replaceAll("\\p{Cf}", "").trim().toLowerCase(Locale.ROOT);
    }

    /** An item with this name sells for this much. */
    public static void learn(String name, double value) {
        if (value <= 0 || name == null || name.isBlank()) return;
        load();
        String k = key(name);
        Double old = values.put(k, value);
        names.putIfAbsent(k, name.trim());
        if (old == null || old != value) {
            dirty = true;
            cache.clear();
        }
    }

    /** The known sell value of an item, or 0. */
    public static double value(String name) {
        load();
        Double v = values.get(key(name));
        return v == null ? 0 : v;
    }

    /** What one of these is worth through its recipe, or null with no recipe. */
    public static Worth crafted(String name) {
        load();
        if (Recipes.get(name) == null) return null;
        return worth(name, new HashSet<>());
    }

    private static Worth worth(String name, Set<String> visiting) {
        String k = key(name);
        Worth c = cache.get(k);
        if (c != null) return c;
        Double v = values.get(k);
        if (v != null && v > 0) return new Worth(v, List.of());
        Recipes.Recipe r = Recipes.get(name);
        if (r == null || !visiting.add(k)) return new Worth(0, List.of(name.trim()));
        double total = 0;
        List<String> missing = new ArrayList<>();
        for (var e : r.ingredients().entrySet()) {
            Worth w = worth(e.getKey(), visiting);
            total += w.total() * e.getValue();
            for (String m : w.missing()) if (!missing.contains(m)) missing.add(m);
        }
        visiting.remove(k);
        Worth out = new Worth(total / r.count(), List.copyOf(missing));
        cache.put(k, out);
        return out;
    }

    /** "fortune = 250" -> fortune's worth per level. Lines that don't parse are skipped. */
    public static double enchants(List<String[]> enchants, List<String> rules) {
        double total = 0;
        for (String[] e : enchants) {
            double per = 0;
            for (String rule : rules) {
                int eq = rule.indexOf('=');
                if (eq < 0 || !rule.substring(0, eq).trim().equalsIgnoreCase(e[0])) continue;
                per = number(rule.substring(eq + 1));
                break;
            }
            double lvl = e[1].isEmpty() ? 1 : number(e[1]);
            total += per * Math.max(1, lvl);
        }
        return total;
    }

    /** One of an item: its sell value, else what its recipe costs; what isn't known goes into missing. */
    private static double materialWorth(String name, List<String> missing) {
        double v = value(name);
        if (v > 0) return v;
        Worth w = crafted(name);
        if (w == null) { if (!missing.contains(name.trim())) missing.add(name.trim()); return 0; }
        for (String m : w.missing()) if (!missing.contains(m)) missing.add(m);
        return w.total();
    }

    /**
     * Enchants with no rule in enchant-values: what their levels cost, from the costs learned at the enchanting table
     * (Enchants), level 1 up to the item's level. Levels not learned yet go into missing ("Fortune IV").
     */
    public static double learnedEnchants(List<String[]> enchants, List<String> rules, List<String> missing) {
        double total = 0;
        for (String[] e : enchants) {
            boolean ruled = false;
            for (String rule : rules) {
                int eq = rule.indexOf('=');
                if (eq > 0 && rule.substring(0, eq).trim().equalsIgnoreCase(e[0])) { ruled = true; break; }
            }
            if (ruled) continue;
            int lvl = e[1].isEmpty() ? 1 : (int) Math.round(number(e[1]));
            for (int l = 1; l <= lvl; l++) {
                java.util.Map<String, Integer> cost = Enchants.cost(e[0], l);
                if (cost == null) { missing.add(Enchants.name(e[0]) + " " + Progression.roman(l)); continue; }
                for (var c : cost.entrySet()) total += materialWorth(c.getKey(), missing) * c.getValue();
            }
        }
        return total;
    }

    /** Tier upgrades 1..tier: the worth of the item each one used up (Enhancements); unknown tiers go into missing. */
    public static double enhancements(int tier, List<String> rules, List<String> missing) {
        double total = 0;
        for (int t = 1; t <= tier; t++) {
            String item = Enhancements.itemFor(t, rules);
            if (item == null) { missing.add("tier " + t + " upgrade item"); continue; }
            total += materialWorth(item, missing);
        }
        return total;
    }

    /** "regex = value" against each modifier line: every match adds its value. */
    public static double modifiers(List<String> modifiers, List<String> rules) {
        double total = 0;
        for (String mod : modifiers) {
            for (String rule : rules) {
                int eq = rule.lastIndexOf('=');
                if (eq <= 0) continue;
                try {
                    if (java.util.regex.Pattern.compile(rule.substring(0, eq).trim()).matcher(mod).find()) {
                        total += number(rule.substring(eq + 1));
                        break;
                    }
                } catch (Exception ignored) {}
            }
        }
        return total;
    }

    private static double number(String s) {
        try { return Double.parseDouble(s.trim().replace(",", "").replace("¢", "")); } catch (Exception e) { return 0; }
    }

    // ---- storage

    private static void load() {
        if (loaded) return;
        loaded = true;
        try (InputStream in = ItemWorth.class.getResourceAsStream("/assets/reachthrough/item-values.txt")) {
            if (in != null) read(new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)).lines().toList());
        } catch (Exception ignored) {}
        try {
            if (Files.exists(FILE)) read(Files.readAllLines(FILE, StandardCharsets.UTF_8));
        } catch (Exception ignored) {}
    }

    private static void read(List<String> lines) {
        for (String l : lines) {
            if (l.isBlank() || l.startsWith("#")) continue;
            int eq = l.lastIndexOf('=');
            if (eq <= 0) continue;
            double v = number(l.substring(eq + 1));
            if (v <= 0) continue;
            String n = l.substring(0, eq).trim();
            values.put(key(n), v);
            names.put(key(n), n);
        }
    }

    /** A recipe was learned or changed: worked-out worths are stale. */
    public static void recipesChanged() {
        cache.clear();
    }

    /** Every tick: write learned values now and then. */
    public static void tick() {
        long now = System.currentTimeMillis();
        if (now - clearedAt > 5_000) { clearedAt = now; cache.clear(); } // recipes get learned too

        if (!dirty || now - savedAt < 10_000) return;
        savedAt = now;
        dirty = false;
        List<String> out = new ArrayList<>();
        out.add("# Sell values seen on items (hypercube:value): name = value. Used to work out what crafted gear is worth.");
        for (var e : values.entrySet()) out.add(names.getOrDefault(e.getKey(), e.getKey()) + " = " + trim(e.getValue()));
        try {
            Files.createDirectories(FILE.getParent());
            Files.write(FILE, out, StandardCharsets.UTF_8);
        } catch (Exception ignored) {}
    }

    private static String trim(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
    }
}
