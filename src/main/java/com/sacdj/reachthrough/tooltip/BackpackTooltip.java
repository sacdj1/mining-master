package com.sacdj.reachthrough.tooltip;

import meteordevelopment.meteorclient.utils.tooltip.MeteorTooltipData;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * A backpack's remembered contents in its tooltip: per backpack a line of text, then its items as a grid of icons
 * with counts. Backpacks inside it follow as their own sections, indented by how deep they are.
 */
public class BackpackTooltip implements ClientTooltipComponent, MeteorTooltipData {
    public record Section(String header, int color, List<ItemStack> items, int depth) {}

    private static final int INDENT = 8;
    private final List<Section> sections;
    private final int columns;

    public BackpackTooltip(List<Section> sections, int columns) {
        this.sections = sections;
        this.columns = Math.max(1, columns);
    }

    @Override
    public ClientTooltipComponent getComponent() {
        return this;
    }

    private int rows(Section s) {
        return (s.items().size() + columns - 1) / columns;
    }

    private int sectionHeight(Font font, Section s) {
        return font.lineHeight + 2 + rows(s) * 18 + (s.items().isEmpty() ? 0 : 2);
    }

    @Override
    public int getHeight(Font font) {
        int h = 0;
        for (Section s : sections) h += sectionHeight(font, s);
        return h;
    }

    @Override
    public int getWidth(Font font) {
        int w = 0;
        for (Section s : sections)
            w = Math.max(w, s.depth() * INDENT + Math.max(font.width(s.header()), Math.min(s.items().size(), columns) * 18));
        return w;
    }

    @Override
    public void extractImage(Font font, int x, int y, int width, int height, GuiGraphicsExtractor g) {
        int top = y;
        for (Section s : sections) {
            int sx = x + s.depth() * INDENT;
            if (s.depth() > 0) g.fill(sx - INDENT + 2, top, sx - INDENT + 3, top + sectionHeight(font, s) - 2, 0x60FFFFFF);
            g.text(font, s.header(), sx, top, s.color(), true);
            int iy0 = top + font.lineHeight + 2;
            for (int i = 0; i < s.items().size(); i++) {
                int ix = sx + (i % columns) * 18, iy = iy0 + (i / columns) * 18;
                g.fill(ix, iy, ix + 17, iy + 17, 0x40FFFFFF);
                if (com.sacdj.reachthrough.modules.GuiHelpers.s().backpackHoverBackgrounds.get())
                    com.sacdj.reachthrough.modules.ItemInfo.drawBackground(g, s.items().get(i), ix, iy);
                g.item(s.items().get(i), ix, iy);
                g.itemDecorations(font, s.items().get(i), ix, iy);
            }
            top += sectionHeight(font, s);
        }
    }
}
