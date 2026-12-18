package com.sacdj.reachthrough;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The museum's own progress, read from the "Museum Progression" item in the Museum menu: items x/y, artifacts x/y,
 * total % and Hermit Score. Saved per server (mining-master/museum/<server>-progress.properties), so the Museum HUD
 * shows it any time; it refreshes whenever you open the Museum.
 * <p>
 * The museum is split into collections (one per mine): the "Collections" menu lists them, locked ones as a barrier
 * with the achievement they need. That list is saved too, and {@link #currentCollection} says which collection an
 * open item page belongs to, so the item index can count per collection.
 */
public final class MuseumProgress {
    /** hermitTag / nextTag: the Hermit Tag now and the next one ("" = not known), nextScore: the score the next tag needs (-1 = none). */
    public record Progress(int items, int itemsTotal, int artifacts, int artifactsTotal, double totalPct, int hermit,
                           String hermitTag, String nextTag, int nextScore) {}

    /** One entry of the Collections menu. Locked ones have no name, only what unlocks them. */
    public record Collection(String name, boolean locked, String requirement) {}

    private static final Pattern ITEMS = Pattern.compile("(?i)\\bitems:.*?\\[(\\d+)\\s*/\\s*(\\d+)]");
    private static final Pattern ARTIFACTS = Pattern.compile("(?i)\\bartifacts:.*?\\[(\\d+)\\s*/\\s*(\\d+)]");
    private static final Pattern TOTAL = Pattern.compile("(?i)\\btotal:.*?(\\d+(?:\\.\\d+)?)\\s*%");
    private static final Pattern HERMIT = Pattern.compile("(?i)hermit score:\\D*(\\d+)");
    /** "☆ Hermit Tag: [⌘] → [|⌘|] (70 Score)", or just the tag once there's no next one. */
    private static final Pattern TAG = Pattern.compile("(?i)hermit tag:\\s*(.+?)\\s*(?:→\\s*(.+?)\\s*\\((\\d+)\\s*score\\))?\\s*$");

    private static String server;
    private static Progress progress;
    private static List<Collection> collections = List.of();
    private static int ticks;
    /** The collection button last under the mouse in the Collections menu (= the one you clicked to open). */
    private static String lastHovered;

    private MuseumProgress() {}

    private static String serverKey() {
        Minecraft mc = Minecraft.getInstance();
        return mc.getCurrentServer() != null ? mc.getCurrentServer().ip.trim().toLowerCase(Locale.ROOT) : "singleplayer";
    }

    private static Path file(String server) {
        return FabricLoader.getInstance().getGameDir().resolve("mining-master").resolve("museum")
            .resolve(server.replaceAll("[^A-Za-z0-9._-]", "_") + "-progress.properties");
    }

    /** The last progress seen on this server, or null. */
    public static Progress get() {
        String s = serverKey();
        if (!s.equals(server)) {
            server = s;
            progress = null;
            collections = List.of();
            try {
                Path f = file(s);
                if (Files.exists(f)) {
                    Properties p = new Properties();
                    try (var in = Files.newBufferedReader(f, StandardCharsets.UTF_8)) { p.load(in); }
                    if (p.containsKey("items")) progress = new Progress(i(p, "items"), i(p, "itemsTotal"), i(p, "artifacts"), i(p, "artifactsTotal"),
                        Double.parseDouble(p.getProperty("totalPct", "-1")), i(p, "hermit"),
                        p.getProperty("hermitTag", ""), p.getProperty("nextTag", ""), p.containsKey("nextScore") ? i(p, "nextScore") : -1);
                    collections = parseCollections(p.getProperty("collections", ""));
                }
            } catch (Exception ignored) {}
        }
        return progress;
    }

    /** The collections from the Collections menu, in menu order (empty until it's been opened once). */
    public static List<Collection> collections() {
        get();
        return collections;
    }

    /**
     * Which collection a menu with this title shows: "Valley Mine Collection" -> "Valley Mine". If the title doesn't
     * name it, the collection button you last clicked. Null if unknown (e.g. the old single "Item Collection").
     */
    public static String currentCollection(String title) {
        String t = clean(title);
        String n = collectionName(t);
        if (n != null) return n;
        return t.equalsIgnoreCase("Item Collection") ? null : lastHovered;
    }

    /** DF pads menu titles with invisible characters (zero-width non-joiners): drop them. */
    private static String clean(String s) {
        return s.replaceAll("\\p{Cf}", "").strip();
    }

    private static String collectionName(String s) {
        s = clean(s);
        if (!s.toLowerCase(Locale.ROOT).endsWith(" collection")) return null;
        String n = s.substring(0, s.length() - " collection".length()).strip();
        return n.isEmpty() || n.equalsIgnoreCase("item") ? null : n;
    }

    private static List<Collection> parseCollections(String s) {
        List<Collection> out = new ArrayList<>();
        for (String e : s.split(";;")) {
            String[] f = e.split("\\|", -1);
            if (f.length == 3) out.add(new Collection(f[0], f[1].equals("1"), f[2]));
        }
        return out;
    }

    private static int i(Properties p, String k) {
        try { return Integer.parseInt(p.getProperty(k, "-1")); } catch (NumberFormatException e) { return -1; }
    }

    /** Every tick: a menu with a "Museum Progression" item open -> read it (twice a second at most). */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !(mc.gui.screen() instanceof AbstractContainerScreen<?> scr)) return;
        boolean list = clean(scr.getTitle().getString()).equalsIgnoreCase("Collections");
        if (list) {
            Slot h = ((com.sacdj.reachthrough.mixin.AbstractContainerScreenAccessor) scr).reachthrough$hoveredSlot();
            if (h != null && h.hasItem() && h.container != mc.player.getInventory()) {
                String n = collectionName(h.getItem().getHoverName().getString());
                if (n != null) lastHovered = n;
            }
        }
        if (++ticks % 10 != 0) return;
        if (list) { readCollections(scr); return; }
        for (Slot sl : scr.getMenu().slots) {
            if (sl.container == mc.player.getInventory() || !sl.hasItem()) continue;
            ItemStack st = sl.getItem();
            if (!st.getHoverName().getString().trim().equalsIgnoreCase("Museum Progression")) continue;
            read(st);
            return;
        }
    }

    private static final java.util.regex.Pattern NAV = java.util.regex.Pattern.compile("(?i)^(close|back|go back|next page|previous page|info|museum)$");

    private static void readCollections(AbstractContainerScreen<?> scr) {
        Minecraft mc = Minecraft.getInstance();
        List<Collection> found = new ArrayList<>();
        for (Slot sl : scr.getMenu().slots) {
            if (sl.container == mc.player.getInventory() || !sl.hasItem()) continue;
            ItemStack st = sl.getItem();
            String name = clean(st.getHoverName().getString());
            String n = collectionName(name);
            if (n == null && !name.isEmpty() && !name.equalsIgnoreCase("LOCKED") && !NAV.matcher(name).find()
                && !(st.getItem() instanceof net.minecraft.world.item.BlockItem bi && bi.getBlock() instanceof net.minecraft.world.level.block.StainedGlassPaneBlock)) {
                n = name; // a mine's button without " Collection" in its name
            }
            if (n != null) { found.add(new Collection(n, false, "")); continue; }
            if (!name.equalsIgnoreCase("LOCKED")) continue;
            // Lore: " Achievement Required:" then the achievement's name.
            String req = "";
            ItemLore lore = st.get(DataComponents.LORE);
            if (lore != null) {
                List<Component> lines = lore.lines();
                for (int i = 0; i < lines.size(); i++) {
                    if (!lines.get(i).getString().toLowerCase(Locale.ROOT).contains("required")) continue;
                    if (i + 1 < lines.size()) req = lines.get(i + 1).getString().strip();
                    break;
                }
            }
            found.add(new Collection("", true, req.replace("|", "/").replace(";;", ";")));
        }
        if (found.isEmpty()) return;
        get();
        if (found.equals(collections)) return;
        collections = List.copyOf(found);
        save();
    }

    private static void save() {
        Properties out = new Properties();
        if (progress != null) {
            out.setProperty("items", "" + progress.items());
            out.setProperty("itemsTotal", "" + progress.itemsTotal());
            out.setProperty("artifacts", "" + progress.artifacts());
            out.setProperty("artifactsTotal", "" + progress.artifactsTotal());
            out.setProperty("totalPct", "" + progress.totalPct());
            out.setProperty("hermit", "" + progress.hermit());
            out.setProperty("hermitTag", progress.hermitTag());
            out.setProperty("nextTag", progress.nextTag());
            out.setProperty("nextScore", "" + progress.nextScore());
        }
        StringBuilder cs = new StringBuilder();
        for (Collection c : collections) {
            if (cs.length() > 0) cs.append(";;");
            cs.append(c.name()).append('|').append(c.locked() ? "1" : "0").append('|').append(c.requirement());
        }
        out.setProperty("collections", cs.toString());
        try {
            Path f = file(server);
            Files.createDirectories(f.getParent());
            try (var w = Files.newBufferedWriter(f, StandardCharsets.UTF_8)) { out.store(w, "Museum progress, read from the Museum menu"); }
        } catch (Exception ignored) {}
    }

    private static void read(ItemStack st) {
        Progress p = parse(st);
        if (p == null) return;
        get();
        if (p.equals(progress)) return;
        progress = p;
        save();
    }

    /** What a Museum Progression item says (items, artifacts, total %, Hermit Score and Tag), or null if it says none of it. */
    public static Progress parse(ItemStack st) {
        ItemLore lore = st.get(DataComponents.LORE);
        if (lore == null) return null;
        int items = -1, itemsTotal = -1, arts = -1, artsTotal = -1, hermit = -1, nextScore = -1;
        String tag = "", next = "";
        double pct = -1;
        for (Component c : lore.lines()) {
            String l = c.getString();
            Matcher m;
            if ((m = ARTIFACTS.matcher(l)).find()) { arts = Integer.parseInt(m.group(1)); artsTotal = Integer.parseInt(m.group(2)); }
            else if ((m = ITEMS.matcher(l)).find()) { items = Integer.parseInt(m.group(1)); itemsTotal = Integer.parseInt(m.group(2)); }
            else if ((m = TOTAL.matcher(l)).find()) pct = Double.parseDouble(m.group(1));
            if ((m = HERMIT.matcher(l)).find()) hermit = Integer.parseInt(m.group(1));
            if ((m = TAG.matcher(l.trim())).find()) {
                tag = m.group(1);
                if (m.group(2) != null) { next = m.group(2); nextScore = Integer.parseInt(m.group(3)); }
            }
        }
        if (items < 0 && arts < 0) return null;
        return new Progress(items, itemsTotal, arts, artsTotal, pct, hermit, tag, next, nextScore);
    }
}
