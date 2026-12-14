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
import java.util.Locale;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The museum's own progress, read from the "Museum Progression" item in the Museum menu: items x/y, artifacts x/y,
 * total % and Hermit Score. Saved per server (mining-master/museum/<server>-progress.properties), so the Museum HUD
 * shows it any time; it refreshes whenever you open the Museum.
 */
public final class MuseumProgress {
    public record Progress(int items, int itemsTotal, int artifacts, int artifactsTotal, double totalPct, int hermit) {}

    private static final Pattern ITEMS = Pattern.compile("(?i)\\bitems:.*?\\[(\\d+)\\s*/\\s*(\\d+)]");
    private static final Pattern ARTIFACTS = Pattern.compile("(?i)\\bartifacts:.*?\\[(\\d+)\\s*/\\s*(\\d+)]");
    private static final Pattern TOTAL = Pattern.compile("(?i)\\btotal:.*?(\\d+(?:\\.\\d+)?)\\s*%");
    private static final Pattern HERMIT = Pattern.compile("(?i)hermit score:\\s*(\\d+)");

    private static String server;
    private static Progress progress;
    private static int ticks;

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
            try {
                Path f = file(s);
                if (Files.exists(f)) {
                    Properties p = new Properties();
                    try (var in = Files.newBufferedReader(f, StandardCharsets.UTF_8)) { p.load(in); }
                    progress = new Progress(i(p, "items"), i(p, "itemsTotal"), i(p, "artifacts"), i(p, "artifactsTotal"),
                        Double.parseDouble(p.getProperty("totalPct", "-1")), i(p, "hermit"));
                }
            } catch (Exception ignored) {}
        }
        return progress;
    }

    private static int i(Properties p, String k) {
        try { return Integer.parseInt(p.getProperty(k, "-1")); } catch (NumberFormatException e) { return -1; }
    }

    /** Every tick: a menu with a "Museum Progression" item open -> read it (twice a second at most). */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !(mc.gui.screen() instanceof AbstractContainerScreen<?> scr) || ++ticks % 10 != 0) return;
        for (Slot sl : scr.getMenu().slots) {
            if (sl.container == mc.player.getInventory() || !sl.hasItem()) continue;
            ItemStack st = sl.getItem();
            if (!st.getHoverName().getString().trim().equalsIgnoreCase("Museum Progression")) continue;
            read(st);
            return;
        }
    }

    private static void read(ItemStack st) {
        ItemLore lore = st.get(DataComponents.LORE);
        if (lore == null) return;
        int items = -1, itemsTotal = -1, arts = -1, artsTotal = -1, hermit = -1;
        double pct = -1;
        for (Component c : lore.lines()) {
            String l = c.getString();
            Matcher m;
            if ((m = ARTIFACTS.matcher(l)).find()) { arts = Integer.parseInt(m.group(1)); artsTotal = Integer.parseInt(m.group(2)); }
            else if ((m = ITEMS.matcher(l)).find()) { items = Integer.parseInt(m.group(1)); itemsTotal = Integer.parseInt(m.group(2)); }
            else if ((m = TOTAL.matcher(l)).find()) pct = Double.parseDouble(m.group(1));
            if ((m = HERMIT.matcher(l)).find()) hermit = Integer.parseInt(m.group(1));
        }
        if (items < 0 && arts < 0) return;
        Progress p = new Progress(items, itemsTotal, arts, artsTotal, pct, hermit);
        get();
        if (p.equals(progress)) return;
        progress = p;
        Properties out = new Properties();
        out.setProperty("items", "" + items);
        out.setProperty("itemsTotal", "" + itemsTotal);
        out.setProperty("artifacts", "" + arts);
        out.setProperty("artifactsTotal", "" + artsTotal);
        out.setProperty("totalPct", "" + pct);
        out.setProperty("hermit", "" + hermit);
        try {
            Path f = file(server);
            Files.createDirectories(f.getParent());
            try (var w = Files.newBufferedWriter(f, StandardCharsets.UTF_8)) { out.store(w, "Museum progress, read from the Museum menu"); }
        } catch (Exception ignored) {}
    }
}
