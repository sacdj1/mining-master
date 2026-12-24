package com.sacdj.reachthrough;

import com.sacdj.reachthrough.hud.StatusHud;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import meteordevelopment.meteorclient.utils.render.color.Color;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Progression goals: pick craftable items (.goal <item>) and enchant levels (.goal enchant <enchant> <level>) and get
 * guided to them. Each goal's recipe tree is checked against your inventory: what you already have, what you can
 * craft right now, what still needs crafting and which materials you still have to find. Goals share your inventory
 * in their order, so an item is never counted for two goals.
 */
public final class Progression {
    private static final Path FILE = FabricLoader.getInstance().getGameDir().resolve("mining-master").resolve("goal.txt");
    private static final List<String> goals = new ArrayList<>();
    private static boolean loaded;

    private Progression() {}

    /** A goal line: "Item", "Item*N" (N of it) or "enchant|Name|level". */
    public record Goal(String item, int count, String enchant, int level) {
        public boolean isEnchant() { return enchant != null; }

        public String label() {
            return isEnchant() ? Enchants.name(enchant) + " " + roman(level) : item + (count > 1 ? " ×" + count : "");
        }

        String line() {
            return isEnchant() ? "enchant|" + Enchants.name(enchant) + "|" + level : item + (count > 1 ? "*" + count : "");
        }

        static Goal parse(String l) {
            l = l.trim();
            if (l.startsWith("enchant|")) {
                String[] f = l.split("\\|");
                try { return f.length >= 3 ? new Goal(null, 1, f[1].trim(), Integer.parseInt(f[2].trim())) : null; }
                catch (NumberFormatException e) { return null; }
            }
            int star = l.lastIndexOf('*');
            if (star > 0) {
                try { return new Goal(l.substring(0, star).trim(), Math.max(1, Integer.parseInt(l.substring(star + 1).trim())), null, 0); }
                catch (NumberFormatException ignored) {}
            }
            return l.isEmpty() ? null : new Goal(l, 1, null, 0);
        }
    }

    public static String roman(int n) {
        String[] r = {"", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
        return n >= 0 && n < r.length ? r[n] : String.valueOf(n);
    }

    private static void load() {
        if (loaded) return;
        loaded = true;
        try {
            if (Files.exists(FILE)) for (String l : Files.readAllLines(FILE, StandardCharsets.UTF_8)) {
                Goal g = Goal.parse(l);
                if (g != null) goals.add(g.line());
            }
        } catch (Exception ignored) {}
    }

    private static void save() {
        try {
            Files.createDirectories(FILE.getParent());
            Files.write(FILE, goals, StandardCharsets.UTF_8);
        } catch (Exception ignored) {}
    }

    public static List<Goal> goals() {
        load();
        List<Goal> out = new ArrayList<>();
        for (String l : goals) {
            Goal g = Goal.parse(l);
            if (g != null) out.add(g);
        }
        return out;
    }

    /** The first goal's item (older callers), or null. */
    public static String goal() {
        List<Goal> g = goals();
        return g.isEmpty() ? null : g.get(0).label();
    }

    /** Adds a goal; one that's already there (same item / same enchant) is replaced, keeping its place. */
    public static void addGoal(Goal g) {
        load();
        for (int i = 0; i < goals.size(); i++) {
            Goal o = Goal.parse(goals.get(i));
            if (o != null && same(o, g)) { goals.set(i, g.line()); save(); return; }
        }
        goals.add(g.line());
        save();
    }

    private static boolean same(Goal a, Goal b) {
        if (a.isEnchant() != b.isEnchant()) return false;
        return a.isEnchant() ? Enchants.key(a.enchant).equals(Enchants.key(b.enchant)) : Recipes.key(a.item).equals(Recipes.key(b.item));
    }

    /** Removes goals whose label or item contains the text (any case); how many were removed. */
    public static int removeGoal(String text) {
        load();
        String low = text.trim().toLowerCase(java.util.Locale.ROOT);
        int before = goals.size();
        goals.removeIf(l -> {
            Goal g = Goal.parse(l);
            return g == null || g.label().toLowerCase(java.util.Locale.ROOT).contains(low);
        });
        if (goals.size() != before) save();
        return before - goals.size();
    }

    public static void clearGoals() {
        load();
        goals.clear();
        save();
    }

    /** Older callers: null clears, a name replaces every goal with that one item. */
    public static void setGoal(String name) {
        clearGoals();
        if (name != null && !name.isBlank()) addGoal(new Goal(name.trim(), 1, null, 0));
    }

    // ---- the tree

    public enum State { HAVE, CRAFT_NOW, CRAFT_LATER, FIND }

    public static final class Node {
        public final String name;
        public final int need;
        public int have, crafts;
        public State state;
        public final List<Node> children = new ArrayList<>();
        /** An enchant goal: the levels whose cost isn't known yet. */
        public final List<Integer> unknownLevels = new ArrayList<>();
        public boolean enchant;

        Node(String name, int need) { this.name = name; this.need = need; }

        public boolean ok() { return state == State.HAVE || state == State.CRAFT_NOW; }
    }

    /** Item name (lower case) -> how many you carry. */
    private static Map<String, Integer> inventory() {
        Map<String, Integer> out = new HashMap<>();
        var p = Minecraft.getInstance().player;
        if (p == null) return out;
        var inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (st.isEmpty()) continue;
            String n = st.getHoverName().getString().trim();
            if (!n.isEmpty()) out.merge(Recipes.key(n), st.getCount(), Integer::sum);
        }
        // and what's in the backpacks you carry (read-backpacks)
        for (ItemStack st : Backpacks.carriedItems()) {
            String n = st.getHoverName().getString().trim();
            if (!n.isEmpty()) out.merge(Recipes.key(n), st.getCount(), Integer::sum);
        }
        return out;
    }

    /** The goal's tree against your inventory (items are used up as they're counted, so nothing counts twice). */
    public static Node tree(String target) {
        return expand(target, 1, inventory(), new HashSet<>(), 0);
    }

    /** One goal's tree, using up items from the shared pool. */
    public static Node tree(Goal g, Map<String, Integer> pool) {
        if (!g.isEnchant()) return expand(Recipes.get(g.item) != null ? Recipes.get(g.item).output() : g.item, g.count, pool, new HashSet<>(), 0);
        Node n = new Node(g.label(), g.level);
        n.enchant = true;
        int cur = Enchants.bestCarried(g.enchant);
        n.have = Math.min(cur, g.level);
        if (cur >= g.level) { n.state = State.HAVE; return n; }
        // every level still to buy: its materials, all together
        Map<String, Integer> mats = new LinkedHashMap<>();
        for (int lv = cur + 1; lv <= g.level; lv++) {
            Map<String, Integer> c = Enchants.cost(g.enchant, lv);
            if (c == null) { n.unknownLevels.add(lv); continue; }
            for (var e : c.entrySet()) mats.merge(e.getKey(), e.getValue(), Integer::sum);
        }
        boolean all = n.unknownLevels.isEmpty();
        for (var e : mats.entrySet()) {
            Node c = expand(e.getKey(), e.getValue(), pool, new HashSet<>(), 1);
            n.children.add(c);
            all &= c.ok();
        }
        n.state = all ? State.CRAFT_NOW : State.CRAFT_LATER;
        return n;
    }

    public static Map<String, Integer> pool() {
        return inventory();
    }

    private static Node expand(String name, int qty, Map<String, Integer> pool, Set<String> path, int depth) {
        Node n = new Node(name, qty);
        String k = Recipes.key(name);
        int have = pool.getOrDefault(k, 0);
        n.have = Math.min(have, qty);
        pool.put(k, have - n.have);
        int missing = qty - n.have;
        if (missing == 0) { n.state = State.HAVE; return n; }
        Recipes.Recipe r = Recipes.get(name);
        if (r == null || path.contains(k) || depth > 10) { n.state = State.FIND; return n; }
        n.crafts = (missing + r.count() - 1) / r.count();
        path.add(k);
        boolean all = true;
        for (var e : r.ingredients().entrySet()) {
            Node c = expand(e.getKey(), e.getValue() * n.crafts, pool, path, depth + 1);
            n.children.add(c);
            all &= c.ok();
        }
        path.remove(k);
        n.state = all ? State.CRAFT_NOW : State.CRAFT_LATER;
        return n;
    }

    /** The first thing you can craft right now on the way (deepest first), or null. */
    public static Node nextStep(Node n) {
        if (n.state == State.HAVE || n.state == State.FIND) return null;
        if (n.enchant && n.state == State.CRAFT_NOW) return n;
        for (Node c : n.children) {
            Node s = nextStep(c);
            if (s != null) return s;
        }
        return n.state == State.CRAFT_NOW ? n : null;
    }

    /** Materials with no known recipe that you still need, with amounts. */
    public static Map<String, Integer> toFind(Node n) {
        Map<String, Integer> out = new LinkedHashMap<>();
        collect(n, out);
        return out;
    }

    private static void collect(Node n, Map<String, Integer> out) {
        if (n.state == State.FIND) out.merge(n.name, n.need - n.have, Integer::sum);
        for (Node c : n.children) collect(c, out);
    }

    // ---- HUD lines

    private static final Color GOLD = new Color(255, 200, 60);
    private static final Color CRAFT = new Color(255, 230, 90);

    public static List<StatusHud.Line> lines(boolean showTree, int maxDepth, boolean showFind) {
        List<StatusHud.Line> out = new ArrayList<>();
        List<Goal> all = goals();
        if (all.isEmpty()) {
            out.add(new StatusHud.Line("Goal: none (.goal <item> / .goal enchant <enchant> <level>)", StatusHud.OFF));
            return out;
        }
        Map<String, Integer> pool = inventory();
        Map<String, Integer> find = new LinkedHashMap<>();
        for (Goal g : all) {
            Node root = tree(g, pool);
            Recipes.Recipe r = g.isEnchant() ? null : Recipes.get(g.item);
            String head = "Goal: " + (r != null ? r.output() + (g.count > 1 ? " ×" + g.count : "") : g.label())
                + (r != null && r.tier().equals("T1") ? " [T1: wear the brain hat]" : "")
                + (g.isEnchant() ? "  (have " + roman(root.have) + ")" : "");
            out.add(new StatusHud.Line(head, GOLD));
            if (root.state == State.HAVE) {
                out.add(new StatusHud.Line("  ✔ Done!", StatusHud.ON));
                continue;
            }
            if (!g.isEnchant() && r == null) {
                out.add(new StatusHud.Line("  No recipe known: open it in the Recipes menu once.", StatusHud.WARN));
                continue;
            }
            if (g.isEnchant() && !root.unknownLevels.isEmpty()) {
                StringBuilder lv = new StringBuilder();
                for (int l : root.unknownLevels) lv.append(lv.length() == 0 ? "" : ", ").append(roman(l));
                out.add(new StatusHud.Line("  Cost of level " + lv + " not known: open the " + Enchants.name(g.enchant) + " Enchant menu with the tool one level below.", StatusHud.WARN));
            }
            Node next = nextStep(root);
            if (next != null && next.enchant) out.add(new StatusHud.Line("  Next: enchant " + Enchants.name(g.enchant) + " at the enchanting table", CRAFT));
            else if (next != null) {
                Recipes.Recipe nr = Recipes.get(next.name);
                out.add(new StatusHud.Line("  Next: craft " + next.name + (next.crafts > 1 ? " ×" + next.crafts : "")
                    + (nr != null && nr.tier().equals("T1") ? " [T1]" : ""), CRAFT));
            }
            if (showTree) for (Node c : root.children) tree(c, 2, maxDepth + 1, out);
            for (var e : toFind(root).entrySet()) find.merge(e.getKey(), e.getValue(), Integer::sum);
        }
        if (showFind && !find.isEmpty()) {
            StringBuilder sb = new StringBuilder("Still need: ");
            boolean first = true;
            for (var e : find.entrySet()) {
                if (!first) sb.append(", ");
                first = false;
                sb.append(e.getKey()).append(" ×").append(e.getValue());
            }
            out.add(new StatusHud.Line(sb.toString(), StatusHud.ALERT));
        }
        return out;
    }

    private static void tree(Node n, int depth, int maxDepth, List<StatusHud.Line> out) {
        String indent = "  ".repeat(depth - 1);
        String mark;
        Color col;
        switch (n.state) {
            case HAVE -> { mark = "✔ "; col = StatusHud.ON; }
            case CRAFT_NOW -> { mark = "⚒ "; col = CRAFT; }
            case CRAFT_LATER -> { mark = "◇ "; col = StatusHud.WARN; }
            default -> { mark = "✘ "; col = StatusHud.BAD; }
        }
        Recipes.Recipe rec = n.crafts > 0 ? Recipes.get(n.name) : null;
        String tier = rec != null && rec.tier().equals("T1") ? " [T1]" : "";
        String text = indent + mark + n.name + " " + n.have + "/" + n.need + (n.crafts > 0 ? "  (craft ×" + n.crafts + ")" + tier : "");
        out.add(new StatusHud.Line(text, col));
        if (depth < maxDepth) for (Node c : n.children) tree(c, depth + 1, maxDepth, out);
    }
}
