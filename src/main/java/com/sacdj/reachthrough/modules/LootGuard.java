package com.sacdj.reachthrough.modules;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.regex.Pattern;

/**
 * Used by Auto Extract: is this open menu a real storage container, not a server menu
 * (crafting, shop, processor...) that happens to be a chest-style window?
 */
final class LootGuard {
    private LootGuard() {}

    private static final String SMALL = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫʀꜱᴛᴜᴠᴡxʏᴢ";

    /** Title as plain lower-case text: small-caps letters turned into normal ones, invisible characters removed. */
    static String plainTitle(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            int k = SMALL.indexOf(c);
            if (k >= 0) sb.append((char) ('a' + k));
            else if (Character.getType(c) != Character.FORMAT) sb.append(Character.toLowerCase(c));
        }
        return sb.toString().trim();
    }

    /**
     * True only for a chest / barrel / shulker style menu whose title doesn't match skipRegex and that has no GUI
     * filler (blank-named or tooltip-hidden items, the panes server menus are built from).
     */
    static boolean isLootContainer(AbstractContainerScreen<?> scr, String skipRegex) {
        if (!(scr.getMenu() instanceof ChestMenu) && !(scr.getMenu() instanceof ShulkerBoxMenu)) return false;
        String title = scr.getTitle().getString();
        if (matches(skipRegex, title) || matches(skipRegex, plainTitle(title))) return false;
        var pinv = Minecraft.getInstance().player == null ? null : Minecraft.getInstance().player.getInventory();
        for (Slot sl : scr.getMenu().slots) {
            if (sl.container == pinv || !sl.hasItem()) continue;
            if (isFiller(sl.getItem())) return false;
        }
        return true;
    }

    private static boolean isFiller(ItemStack st) {
        var td = st.get(DataComponents.TOOLTIP_DISPLAY);
        if (td != null && td.hideTooltip()) return true;
        return st.has(DataComponents.CUSTOM_NAME) && st.getHoverName().getString().isBlank();
    }

    private static boolean matches(String regex, String text) {
        if (regex == null || regex.isBlank()) return false;
        try {
            return Pattern.compile(regex).matcher(text).find();
        } catch (Exception e) {
            return false;
        }
    }
}
