package com.sacdj.reachthrough;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;

/**
 * Mining Masters crafting recipes. The T0 (base) and T1 (brain hat) recipes ship in the jar (assets/reachthrough/recipes.txt);
 * any recipe
 * you look at in game ("Viewing X Recipe" menus) is learned and saved to mining-master/recipes.txt, which wins.
 * A recipe is a 3x3 grid (menu slots 11-13, 20-22, 29-31) and an output (slot 24).
 */
public final class Recipes {
    /** tier: "T0" (base), "T1" (wearing the brain hat), or "" if not known. */
    public record Recipe(String output, int count, String[] grid, String tier) {
        /** Ingredient name -> how many per craft, in grid order. */
        public Map<String, Integer> ingredients() {
            Map<String, Integer> out = new LinkedHashMap<>();
            for (String cell : grid) {
                if (cell == null || cell.isBlank()) continue;
                String name = cell;
                int n = 1;
                int star = cell.lastIndexOf('*');
                if (star > 0) {
                    try {
                        n = Integer.parseInt(cell.substring(star + 1));
                        name = cell.substring(0, star);
                    } catch (NumberFormatException ignored) {}
                }
                out.merge(name, n, Integer::sum);
            }
            return out;
        }

        String line() {
            return output + "|" + count + "|" + String.join("|", grid) + "|" + tier;
        }

        /** Same recipe (tier aside). */
        boolean sameAs(Recipe o) {
            return o != null && output.equals(o.output) && count == o.count && Arrays.equals(grid, o.grid);
        }
    }

    private static final int[] GRID = {11, 12, 13, 20, 21, 22, 29, 30, 31};
    private static final int OUTPUT = 24;
    private static final java.util.regex.Pattern VIEWING = java.util.regex.Pattern.compile("(?i)^viewing (.+) recipe$");
    private static final Path FILE = FabricLoader.getInstance().getGameDir().resolve("mining-master").resolve("recipes.txt");

    private static final Map<String, Recipe> recipes = new LinkedHashMap<>();
    /**
     * Other recipes seen for the same item (older or alternative ones): an item can have more than one way to make
     * it, or the plot can change a recipe. The one viewed last is the one used (recipes); the rest are kept here.
     */
    private static final Map<String, List<Recipe>> others = new LinkedHashMap<>();
    private static boolean loaded;

    private Recipes() {}

    public static String key(String name) {
        return name.trim().toLowerCase(Locale.ROOT);
    }

    public static Recipe get(String name) {
        load();
        Override o = overrides().get(key(name));
        if (o != null) {
            if (o.none()) return null;
            if (o.recipe() != null) return o.recipe();
            List<Recipe> v = learnedVariants(name);
            if (o.pick() >= 1 && o.pick() <= v.size()) return v.get(o.pick() - 1);
        }
        return recipes.get(key(name));
    }

    /** Every recipe seen for this item: the one in use first, then the others. */
    public static List<Recipe> variants(String name) {
        List<Recipe> out = new ArrayList<>(learnedVariants(name));
        Recipe used = get(name);
        out.removeIf(r -> r == used);
        if (used != null) out.add(0, used);
        return out;
    }

    /** The recipes learned from menus (and bundled), in use first: what #N in recipe-overrides counts. */
    public static List<Recipe> learnedVariants(String name) {
        load();
        List<Recipe> out = new ArrayList<>();
        Recipe r = recipes.get(key(name));
        if (r != null) out.add(r);
        out.addAll(others.getOrDefault(key(name), List.of()));
        return out;
    }

    public static Collection<Recipe> all() {
        load();
        Map<String, Recipe> out = new LinkedHashMap<>();
        for (String k : recipes.keySet()) {
            Recipe r = get(k);
            if (r != null) out.put(k, r);
        }
        for (var e : overrides().entrySet()) {
            Recipe r = get(e.getKey());
            if (r != null) out.putIfAbsent(e.getKey(), r);
        }
        return out.values();
    }

    // ---- recipe-overrides (GUI Helpers > Recipe Trees)

    /** One override: a recipe of your own, none (a raw material), or pick = the N-th learned recipe. */
    public record Override(Recipe recipe, boolean none, int pick) {}

    private static List<String> overridesFrom = List.of();
    private static Map<String, Override> overrideMap = Map.of();

    /** Is this item's recipe set in recipe-overrides? */
    public static boolean overridden(String name) {
        return overrides().containsKey(key(name));
    }

    private static Map<String, Override> overrides() {
        var g = com.sacdj.reachthrough.modules.GuiHelpers.s();
        List<String> raw = g == null ? List.of() : g.recipeOverrides.get();
        if (raw.equals(overridesFrom)) return overrideMap;
        Map<String, Override> map = new LinkedHashMap<>();
        for (String line : raw) {
            Map.Entry<String, Override> e = parseOverride(line);
            if (e != null) map.put(key(e.getKey()), e.getValue());
        }
        overridesFrom = new ArrayList<>(raw);
        overrideMap = map;
        ItemWorth.recipesChanged();
        return map;
    }

    private static final java.util.regex.Pattern MAKES = java.util.regex.Pattern.compile("(?i)^(.+?)\\s*(?:x|\\*)\\s*(\\d+)$");
    private static final java.util.regex.Pattern LEAD = java.util.regex.Pattern.compile("^(\\d+)\\s*x?\\s+(.+)$");
    private static final java.util.regex.Pattern TRAIL = java.util.regex.Pattern.compile("(?i)^(.+?)\\s*(?:\\*|\\bx)\\s*(\\d+)$");

    /** "Output [xN] = 3 A, B*2, C x4" / "Output = none" / "Output = #2" -> (output name, override), or null if it doesn't parse. */
    public static Map.Entry<String, Override> parseOverride(String line) {
        if (line == null) return null;
        int eq = line.indexOf('=');
        if (eq <= 0) return null;
        String left = line.substring(0, eq).trim(), right = line.substring(eq + 1).trim();
        int makes = 1;
        var m = MAKES.matcher(left);
        if (m.matches()) { left = m.group(1).trim(); makes = Math.max(1, Integer.parseInt(m.group(2))); }
        if (left.isEmpty() || right.isEmpty()) return null;
        if (right.equalsIgnoreCase("none") || right.equalsIgnoreCase("raw")) return Map.entry(left, new Override(null, true, 0));
        if (right.matches("#\\d+")) return Map.entry(left, new Override(null, false, Integer.parseInt(right.substring(1))));
        List<String> cells = new ArrayList<>();
        for (String part : right.split("[,;+]")) {
            String p = part.trim();
            if (p.isEmpty()) continue;
            int n = 1;
            var lm = LEAD.matcher(p);
            var tm = TRAIL.matcher(p);
            if (lm.matches()) { n = Integer.parseInt(lm.group(1)); p = lm.group(2).trim(); }
            else if (tm.matches()) { n = Integer.parseInt(tm.group(2)); p = tm.group(1).trim(); }
            if (n <= 0 || p.isEmpty()) continue;
            cells.add(n == 1 ? p : p + "*" + n);
        }
        if (cells.isEmpty()) return null;
        while (cells.size() < 9) cells.add("");
        return Map.entry(left, new Override(new Recipe(left, makes, cells.toArray(new String[0]), ""), false, 0));
    }

    /** The override line for this recipe (as .recipe set writes it). */
    public static String overrideLine(Recipe r) {
        List<String> parts = new ArrayList<>();
        r.ingredients().forEach((n, c) -> parts.add(c == 1 ? n : c + " " + n));
        return r.output() + (r.count() > 1 ? " x" + r.count() : "") + " = " + String.join(", ", parts);
    }

    private static void load() {
        if (loaded) return;
        loaded = true;
        try (InputStream in = Recipes.class.getResourceAsStream("/assets/reachthrough/recipes.txt")) {
            if (in != null) read(new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)).lines().toList());
        } catch (Exception ignored) {}
        try {
            if (Files.exists(FILE)) read(Files.readAllLines(FILE, StandardCharsets.UTF_8));
        } catch (Exception ignored) {}
    }

    private static void read(List<String> lines) {
        for (String l : lines) {
            if (l.isBlank() || l.startsWith("#")) continue;
            String[] f = l.split("\\|", -1);
            boolean alt = f.length > 0 && f[0].equals("alt");
            if (alt) f = Arrays.copyOfRange(f, 1, f.length);
            if (f.length < 11 || f[0].isBlank()) continue;
            int count;
            try { count = Integer.parseInt(f[1].trim()); } catch (NumberFormatException e) { continue; }
            String tier = f.length > 11 ? f[11].trim() : "";
            Recipe old = recipes.get(key(f[0]));
            if (tier.isEmpty() && old != null) tier = old.tier(); // a learned copy keeps the bundled tier
            Recipe r = new Recipe(f[0].trim(), Math.max(1, count), Arrays.copyOfRange(f, 2, 11), tier);
            if (alt) { addOther(r); continue; }
            if (old != null && !old.sameAs(r) && old.tier().equals(tier)) addOther(old); // a learned recipe over a bundled one: keep the bundled one too
            recipes.put(key(f[0]), r);
            List<Recipe> o = others.get(key(f[0]));
            if (o != null) o.removeIf(r::sameAs);
        }
    }

    private static void addOther(Recipe r) {
        List<Recipe> o = others.computeIfAbsent(key(r.output()), k -> new ArrayList<>());
        if (o.stream().noneMatch(r::sameAs)) o.add(r);
    }

    private static void save() {
        List<String> out = new ArrayList<>();
        out.add("# Learned from 'Viewing X Recipe' menus: output|count|3x3 grid (slots 11-13, 20-22, 29-31)|tier. name*N = N of an item. Tier T0 = base, T1 = brain hat.");
        for (Recipe r : recipes.values()) out.add(r.line());
        out.add("# alt| = another recipe seen for the same item (an alternative, or one the plot changed); the line above is the one used.");
        for (List<Recipe> o : others.values()) for (Recipe r : o) out.add("alt|" + r.line());
        try {
            Files.createDirectories(FILE.getParent());
            Files.write(FILE, out, StandardCharsets.UTF_8);
        } catch (Exception ignored) {}
    }

    // ---- learning

    private static Object lastScreen, learnedScreen;
    private static long openedAt;

    /** Every tick: while a "Viewing X Recipe" menu is open (and filled), learn or update that recipe. */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !(mc.gui.screen() instanceof AbstractContainerScreen<?> scr)) { lastScreen = null; return; }
        long now = System.currentTimeMillis();
        if (scr != lastScreen) { lastScreen = scr; openedAt = now; }
        if (now - openedAt < 300 || scr == learnedScreen) return; // checked every tick until this screen is learned
        Matcher m = VIEWING.matcher(plain(scr.getTitle().getString()));
        if (!m.find()) return;
        var slots = scr.getMenu().slots;
        if (slots.size() <= 31) return;
        ItemStack out = slots.get(OUTPUT).getItem();
        String name = out.isEmpty() ? "" : out.getHoverName().getString().trim();
        if (name.isEmpty() || !name.equalsIgnoreCase(m.group(1).trim())) return; // not filled in yet
        String[] grid = new String[9];
        boolean any = false;
        for (int i = 0; i < 9; i++) {
            Slot sl = slots.get(GRID[i]);
            ItemStack st = sl.getItem();
            String n = st.isEmpty() ? "" : st.getHoverName().getString().trim().replace("|", "/");
            if (!n.isEmpty()) any = true;
            grid[i] = n.isEmpty() ? "" : st.getCount() > 1 ? n + "*" + st.getCount() : n;
        }
        if (!any) return;
        load();
        Recipe old = recipes.get(key(name));
        Recipe r = new Recipe(name.replace("|", "/"), Math.max(1, out.getCount()), grid, old != null ? old.tier() : "");
        learnedScreen = scr;
        com.sacdj.reachthrough.modules.SavedRecipes.recipeViewed(scr, name); // a saved copy follows a changed recipe
        if (r.sameAs(old)) return;
        if (old != null) addOther(old);
        List<Recipe> o = others.get(key(name));
        if (o != null) o.removeIf(r::sameAs);
        recipes.put(key(name), r);
        save();
        ItemWorth.recipesChanged(); // worth / goal calculations use the new recipe straight away
        org.slf4j.LoggerFactory.getLogger("Mining Master").info("Recipes: {} {}", old == null ? "learned" : "changed:", old == null ? name : old.line() + " -> " + r.line());
    }

    /** Title text without invisible formatting characters. */
    private static String plain(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) if (Character.getType(s.charAt(i)) != Character.FORMAT) sb.append(s.charAt(i));
        return sb.toString().trim();
    }
}
