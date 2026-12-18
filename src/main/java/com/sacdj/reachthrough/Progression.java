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
 * Progression goal: pick a craftable item (.goal <item>) and get guided to it. The recipe tree is checked against
 * your inventory: what you already have, what you can craft right now, what still needs crafting and which
 * materials you still have to find.
 */
public final class Progression {
    private static final Path FILE = FabricLoader.getInstance().getGameDir().resolve("mining-master").resolve("goal.txt");
    private static String goal;
    private static boolean loaded;

    private Progression() {}

    public static String goal() {
        if (!loaded) {
            loaded = true;
            try {
                if (Files.exists(FILE)) {
                    String g = Files.readString(FILE, StandardCharsets.UTF_8).trim();
                    goal = g.isEmpty() ? null : g;
                }
            } catch (Exception ignored) {}
        }
        return goal;
    }

    public static void setGoal(String name) {
        goal();
        goal = name == null || name.isBlank() ? null : name.trim();
        try {
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE, goal == null ? "" : goal, StandardCharsets.UTF_8);
        } catch (Exception ignored) {}
    }

    // ---- the tree

    public enum State { HAVE, CRAFT_NOW, CRAFT_LATER, FIND }

    public static final class Node {
        public final String name;
        public final int need;
        public int have, crafts;
        public State state;
        public final List<Node> children = new ArrayList<>();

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
        String g = goal();
        if (g == null) {
            out.add(new StatusHud.Line("Goal: none (.goal <item>)", StatusHud.OFF));
            return out;
        }
        Recipes.Recipe r = Recipes.get(g);
        String name = r != null ? r.output() : g;
        Node root = tree(name);
        out.add(new StatusHud.Line("Goal: " + name + (r != null && r.tier().equals("T1") ? " [T1: wear the brain hat]" : ""), GOLD));
        if (root.state == State.HAVE) {
            out.add(new StatusHud.Line("✔ You have it!", StatusHud.ON));
            return out;
        }
        if (r == null) {
            out.add(new StatusHud.Line("No recipe known: open it in the Recipes menu once.", StatusHud.WARN));
            return out;
        }
        Node next = nextStep(root);
        if (next != null) {
            Recipes.Recipe nr = Recipes.get(next.name);
            out.add(new StatusHud.Line("Next: craft " + next.name + (next.crafts > 1 ? " ×" + next.crafts : "")
                + (nr != null && nr.tier().equals("T1") ? " [T1]" : ""), CRAFT));
        }
        if (showTree) for (Node c : root.children) tree(c, 1, maxDepth, out);
        if (showFind) {
            Map<String, Integer> find = toFind(root);
            if (!find.isEmpty()) {
                StringBuilder sb = new StringBuilder("Still need: ");
                boolean first = true;
                for (var e : find.entrySet()) {
                    if (!first) sb.append(", ");
                    first = false;
                    sb.append(e.getKey()).append(" ×").append(e.getValue());
                }
                out.add(new StatusHud.Line(sb.toString(), StatusHud.ALERT));
            }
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
