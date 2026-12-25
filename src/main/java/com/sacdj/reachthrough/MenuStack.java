package com.sacdj.reachthrough;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;

/**
 * The strip above a menu, shared so our pieces don't cover each other: the search bar takes its place first, then
 * each line drawn above the menu (menu total, purse, processor summary) takes the next free row upwards.
 * Positions are relative to the menu's top edge (negative = above it).
 */
public final class MenuStack {
    private static final int GAP = 2;
    private static int used;

    private MenuStack() {}

    /** Start of a menu's labels each frame: what's taken already (the search bar). */
    public static void begin(AbstractContainerScreen<?> scr) {
        used = com.sacdj.reachthrough.modules.MenuSearch.heightAbove(scr);
    }

    /** Take a row h pixels tall above everything placed so far; returns its top edge relative to the menu's top. */
    public static int above(int h) {
        used += h + GAP;
        return -used;
    }
}
