package com.sacdj.reachthrough;

import meteordevelopment.meteorclient.events.entity.player.InteractBlockEvent;
import meteordevelopment.meteorclient.events.entity.player.InteractEntityEvent;
import meteordevelopment.orbit.EventHandler;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Crafting stations (the crafting table, the Smoothie Maker, ...) all open the same "Crafting Menu", so the Crafting
 * Helper tells them apart itself: each station's Recipes book says which recipes belong to it (books sharing a recipe
 * are the same station), and the spot you clicked to open it is remembered. A Crafting Menu then lists only its own
 * station's saved recipes. Until a station is known (new spot, or the plot moved), open its Recipes book once.
 */
public final class Stations {
    private Stations() {}

    private static final Path FILE = FabricLoader.getInstance().getGameDir().resolve("mining-master").resolve("stations.txt");
    private static final Set<String> NOT_RECIPES = Set.of("close", "back", "go back", "next page", "previous page", "recipes", "info");

    private static final List<Set<String>> kinds = new ArrayList<>();      // recipe names (lower case) per station
    private static final List<double[]> spots = new ArrayList<>();          // x, y, z, kind
    private static boolean loaded;

    /** Station of the Crafting Menu being used: -1 = not known yet. */
    private static int current = -1;
    private static Vec3 clickAt;
    private static long clickMs;
    private static Object lastScreen, learnedBook;
    private static long openedAt;
    /** The Recipes book's station while you flip its pages: every page is the same book, so the same station. */
    private static int bookKind = -1;
    private static boolean pageFlip;
    private static String lastTitle = "";

    public static final Object LISTENER = new Object() {
        @EventHandler
        private void onBlock(InteractBlockEvent e) { click(Vec3.atCenterOf(e.result.getBlockPos())); }

        @EventHandler
        private void onEntity(InteractEntityEvent e) { click(e.entity.position()); }
    };

    private static void click(Vec3 at) {
        clickAt = at;
        clickMs = System.currentTimeMillis();
    }

    private static String key(String name) { return name.trim().toLowerCase(Locale.ROOT); }

    /** Whether this saved recipe belongs to the station whose Crafting Menu is open (true while it isn't known). */
    public static boolean here(String recipeName) {
        load();
        if (current < 0 || current >= kinds.size()) return true;
        return kindOf(recipeName) == current;
    }

    /** A recipe's station: the book that lists it, else the biggest book (the main crafting table). */
    private static int kindOf(String recipeName) {
        String k = key(recipeName);
        int biggest = -1;
        for (int i = 0; i < kinds.size(); i++) {
            if (kinds.get(i).contains(k)) return i;
            if (biggest < 0 || kinds.get(i).size() > kinds.get(biggest).size()) biggest = i;
        }
        return biggest;
    }

    public static boolean known() { load(); return current >= 0 && current < kinds.size(); }

    /** Every tick (from ActivationWatchdog). */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !(mc.gui.screen() instanceof AbstractContainerScreen<?> scr)) { lastScreen = null; lastTitle = ""; return; }
        long now = System.currentTimeMillis();
        String title = plain(scr.getTitle().getString());
        if (scr != lastScreen) {
            // another Recipes page straight after one, with no new click on a station: a page flip of the same book
            pageFlip = title.equalsIgnoreCase("Recipes") && lastScreen != null && lastTitle.equalsIgnoreCase("Recipes")
                && bookKind >= 0 && (clickAt == null || clickMs < openedAt);
            lastScreen = scr;
            openedAt = now;
            // Opened by clicking something: that spot decides the station. Coming back from its book (no click) keeps it.
            if (title.equalsIgnoreCase("Crafting Menu") && clickAt != null && now - clickMs < 3000) {
                load();
                current = spotKind(clickAt);
            }
        }
        lastTitle = title;
        if (title.equalsIgnoreCase("Recipes") && scr != learnedBook && now - openedAt > 300) learnBook(scr);
    }

    private static int spotKind(Vec3 at) {
        for (double[] s : spots) if (at.distanceToSqr(s[0], s[1], s[2]) <= 9) return (int) s[3];
        return -1;
    }

    private static void learnBook(AbstractContainerScreen<?> scr) {
        Set<String> names = new LinkedHashSet<>();
        var slots = scr.getMenu().slots;
        int container = slots.size() - 36;
        for (int i = 0; i < container; i++) {
            ItemStack st = slots.get(i).getItem();
            if (st.isEmpty() || st.is(Items.KNOWLEDGE_BOOK) || st.is(Items.ARROW) || st.is(Items.BARRIER)) continue;
            if (net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(st.getItem()).getPath().endsWith("glass_pane")) continue;
            String n = key(st.getHoverName().getString());
            if (!n.isEmpty() && !NOT_RECIPES.contains(n)) names.add(n);
        }
        if (names.isEmpty()) return; // not filled in yet
        learnedBook = scr;
        load();
        // the book belongs to the station whose Crafting Menu you came from (every page of it); only an unknown station
        // is looked up by the recipes it lists
        boolean sure = pageFlip || (current >= 0 && current < kinds.size());
        int kind = pageFlip && bookKind < kinds.size() ? bookKind : current >= 0 && current < kinds.size() ? current : -1;
        for (int i = 0; i < kinds.size() && kind < 0; i++) for (String n : names) if (kinds.get(i).contains(n)) { kind = i; break; }
        boolean changed = false;
        if (kind < 0) { kinds.add(new LinkedHashSet<>()); kind = kinds.size() - 1; changed = true; }
        if (sure) {
            // a station learned from just this page before (pages used to count as books of their own): merge it in
            for (int i = kinds.size() - 1; i >= 0; i--) {
                if (i == kind || java.util.Collections.disjoint(kinds.get(i), names)) continue;
                kinds.get(kind).addAll(kinds.get(i));
                kinds.remove(i);
                for (double[] s : spots) if ((int) s[3] == i) s[3] = kind; else if ((int) s[3] > i) s[3]--;
                if (kind > i) kind--;
                changed = true;
            }
            for (int i = spots.size() - 1; i > 0; i--) for (int j = 0; j < i; j++) // same spot twice after a merge
                if (spots.get(i)[3] == spots.get(j)[3] && spots.get(i)[0] == spots.get(j)[0] && spots.get(i)[1] == spots.get(j)[1] && spots.get(i)[2] == spots.get(j)[2]) { spots.remove(i); break; }
        }
        changed |= kinds.get(kind).addAll(names);
        // A recipe sits in one book only: take it out of any other.
        for (int i = 0; i < kinds.size(); i++) if (i != kind) changed |= kinds.get(i).removeAll(names);
        current = kind;
        bookKind = kind;
        if (clickAt != null && spotKind(clickAt) != kind) {
            spots.removeIf(s -> clickAt.distanceToSqr(s[0], s[1], s[2]) <= 9);
            spots.add(new double[]{clickAt.x, clickAt.y, clickAt.z, kind});
            changed = true;
        }
        if (changed) save();
    }

    private static void load() {
        if (loaded) return;
        loaded = true;
        try {
            if (!Files.exists(FILE)) return;
            for (String l : Files.readAllLines(FILE, StandardCharsets.UTF_8)) {
                String[] f = l.split("\\|", -1);
                if (f.length >= 2 && f[0].equals("station")) {
                    Set<String> s = new LinkedHashSet<>();
                    for (int i = 1; i < f.length; i++) if (!f[i].isBlank()) s.add(f[i]);
                    kinds.add(s);
                } else if (f.length == 5 && f[0].equals("spot")) {
                    try {
                        spots.add(new double[]{Double.parseDouble(f[1]), Double.parseDouble(f[2]), Double.parseDouble(f[3]), Integer.parseInt(f[4])});
                    } catch (NumberFormatException ignored) {}
                }
            }
        } catch (Exception ignored) {}
    }

    private static void save() {
        List<String> out = new ArrayList<>();
        out.add("# Crafting stations: station|recipes in its Recipes book (the Nth station line is station N-1); spot|x|y|z|station = where you clicked to open it.");
        for (Set<String> k : kinds) out.add("station|" + String.join("|", k));
        for (double[] s : spots) out.add("spot|" + s[0] + "|" + s[1] + "|" + s[2] + "|" + (int) s[3]);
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
