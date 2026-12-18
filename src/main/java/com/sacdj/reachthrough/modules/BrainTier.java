package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.Recipes;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Which crafting recipes you can see / use. Mining Masters hides recipes above your tier: a Big Brain helmet shows
 * Tier 1, a Crystallized Brain Tier 2 ("Displays Tier N ... recipes when worn"), and a Neural Chip in your accessory
 * bag shows ALL. Your helmet is read live; the chip is remembered from the last time a menu with "accessor" in its
 * title was open (it's in or not in there), saved in mining-master/neural-chip.
 */
public final class BrainTier {
    private BrainTier() {}

    public static final int ALL = 99;
    private static final Pattern TIER = Pattern.compile("(?i)displays\\s+tier\\s+(\\d+)");
    private static final Pattern EVERY = Pattern.compile("(?i)displays\\s+all\\b");
    private static final Pattern BAG = Pattern.compile("(?i)accessor");
    private static final Path CHIP_FILE = FabricLoader.getInstance().getGameDir().resolve("mining-master").resolve("neural-chip");
    private static Boolean chip;

    private static String lore(ItemStack st) {
        ItemLore lore = st.get(DataComponents.LORE);
        if (lore == null) return "";
        StringBuilder sb = new StringBuilder();
        for (Component c : lore.lines()) sb.append(c.getString()).append(' ');
        return sb.toString().replaceAll("\\s+", " ");
    }

    /** The tier an item unlocks (0 = none, ALL = everything). */
    private static int unlocks(ItemStack st) {
        if (st == null || st.isEmpty()) return 0;
        String l = lore(st);
        if (EVERY.matcher(l).find()) return ALL;
        Matcher m = TIER.matcher(l);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    public static boolean hasChip() {
        if (chip == null) chip = Files.exists(CHIP_FILE);
        return chip;
    }

    private static void setChip(boolean have) {
        if (hasChip() == have) return;
        chip = have;
        try {
            if (have) {
                Files.createDirectories(CHIP_FILE.getParent());
                Files.writeString(CHIP_FILE, "A Neural Chip was seen in your accessory bag (all recipes shown). Removed when the bag is seen without one.\n");
            } else Files.deleteIfExists(CHIP_FILE);
        } catch (java.io.IOException ignored) {}
    }

    /** The highest recipe tier you can see right now: helmet, or ALL with the chip. */
    public static int playerTier() {
        Minecraft mc = Minecraft.getInstance();
        if (hasChip()) return ALL;
        if (mc.player == null) return 0;
        return unlocks(mc.player.getItemBySlot(EquipmentSlot.HEAD));
    }

    /** What gives the player their tier, for labels. */
    public static String playerSource() {
        if (hasChip()) return "Neural Chip";
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return "nothing";
        ItemStack head = mc.player.getItemBySlot(EquipmentSlot.HEAD);
        return unlocks(head) > 0 ? head.getHoverName().getString() : "nothing";
    }

    /** A recipe's tier from the recipe list (T0 / T1 / ...), or -1 if not known. */
    public static int recipeTier(String output) {
        Recipes.Recipe r = Recipes.get(output);
        if (r == null || r.tier() == null || r.tier().isBlank()) return -1;
        try {
            return Integer.parseInt(r.tier().trim().replaceAll("(?i)^t", ""));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** What unlocks a tier. */
    public static String unlockName(int tier) {
        return tier <= 0 ? "nothing" : tier == 1 ? "Big Brain" : tier == 2 ? "Crystallized Brain" : "Neural Chip";
    }

    public static String tierLabel(int tier) {
        return tier >= ALL ? "ALL" : "T" + tier;
    }

    /** Every tick: while the accessory bag is open, note whether a Neural Chip is in it. */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !(mc.gui.screen() instanceof AbstractContainerScreen<?> scr)) return;
        if (!BAG.matcher(scr.getTitle().getString()).find()) return;
        boolean found = false, any = false;
        for (Slot s : scr.getMenu().slots) {
            if (s.container == mc.player.getInventory() || !s.hasItem()) continue;
            any = true;
            if (unlocks(s.getItem()) == ALL) { found = true; break; }
        }
        if (any) setChip(found);
    }
}
