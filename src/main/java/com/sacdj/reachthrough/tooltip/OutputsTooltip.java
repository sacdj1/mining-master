package com.sacdj.reachthrough.tooltip;

import meteordevelopment.meteorclient.utils.tooltip.MeteorTooltipData;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/** A row of item icons in a tooltip, each with a short line under it (the processor's outputs and their odds). */
public class OutputsTooltip implements ClientTooltipComponent, MeteorTooltipData {
    /** stack = what it looks like, or null if it hasn't been seen (drawn as "?"). */
    public record Cell(ItemStack stack, String label, int color) {}

    private final List<Cell> cells;

    public OutputsTooltip(List<Cell> cells) {
        this.cells = cells;
    }

    @Override
    public ClientTooltipComponent getComponent() {
        return this;
    }

    private static int cellWidth(Font font, Cell c) {
        return Math.max(18, font.width(c.label())) + 4;
    }

    @Override
    public int getHeight(Font font) {
        return 18 + font.lineHeight + 3;
    }

    @Override
    public int getWidth(Font font) {
        int w = 0;
        for (Cell c : cells) w += cellWidth(font, c);
        return w;
    }

    @Override
    public void extractImage(Font font, int x, int y, int width, int height, GuiGraphicsExtractor g) {
        int cx = x;
        for (Cell c : cells) {
            int cw = cellWidth(font, c) - 4;
            int ix = cx + (cw - 16) / 2;
            if (c.stack() != null) {
                g.item(c.stack(), ix, y + 1);
                g.itemDecorations(font, c.stack(), ix, y + 1);
            } else {
                g.text(font, "?", ix + 6, y + 5, 0xFFFF55FF, true);
            }
            g.text(font, c.label(), cx + (cw - font.width(c.label())) / 2, y + 19, c.color(), true);
            cx += cw + 4;
        }
    }
}
