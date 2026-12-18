package com.sacdj.reachthrough.hud;

import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.hud.Alignment;
import meteordevelopment.meteorclient.systems.hud.HudElement;
import meteordevelopment.meteorclient.systems.hud.HudRenderer;
import meteordevelopment.meteorclient.utils.render.color.Color;

import java.util.ArrayList;
import java.util.List;

/**
 * The lines (and progress bars) of one HUD element, drawn aligned inside its box. Measured first, then drawn, so with
 * Auto alignment an element on the right side of the screen keeps its text against the right edge and grows to the
 * left instead of jumping around when a line gets longer or shorter.
 */
public final class Rows {
    /** One icon in an icon row, with a short text after it. */
    public record Icon(net.minecraft.world.item.ItemStack stack, String text, Color color) {}

    /** One coloured piece of a multi-colour line. */
    public record Seg(String text, Color color) {}

    private record Row(String text, Color color, double bar, Color barColor, List<Icon> icons, double iconScale, List<Seg> segs) {
        Row(String text, Color color, double bar, Color barColor) { this(text, color, bar, barColor, null, 1, null); }
        Row(String text, Color color, double bar, Color barColor, List<Icon> icons, double iconScale) { this(text, color, bar, barColor, icons, iconScale, null); }
    }

    private static final Color BAR_BG = new Color(0, 0, 0, 160);
    private final List<Row> rows = new ArrayList<>();

    public Rows text(String text, Color color) {
        rows.add(new Row(text, color, 0, null));
        return this;
    }

    /** A line made of differently coloured pieces. */
    public Rows segments(List<Seg> segs) {
        if (!segs.isEmpty()) rows.add(new Row(null, null, 0, null, null, 1, List.copyOf(segs)));
        return this;
    }

    private static double segsWidth(HudRenderer r, List<Seg> segs, boolean shadow, double scale) {
        double w = 0;
        for (Seg sg : segs) w += r.textWidth(sg.text(), shadow, scale);
        return w;
    }

    /** A thin bar across the element's full width, filled to progress (0..1). */
    public Rows bar(double progress, Color color) {
        rows.add(new Row(null, null, Math.max(0, Math.min(1, progress)), color));
        return this;
    }

    /** A row of item icons (null stack = "?"), each followed by its text. */
    public Rows icons(List<Icon> icons) {
        return icons(icons, 1);
    }

    /** Same, with the icons iconScale times their normal size (the text stays the element's size). */
    public Rows icons(List<Icon> icons, double iconScale) {
        if (!icons.isEmpty()) rows.add(new Row(null, null, 0, null, icons, iconScale));
        return this;
    }

    /**
     * The HUD draws in window pixels: text is scaled up by the GUI scale, items aren't. So icons are sized from the
     * text: a normal (1x) icon is as tall as an item next to 9px text would be, 16/9 of a line. Returns that size.
     */
    private static double iconPx(HudRenderer r, boolean shadow, double scale, double iconScale) {
        return r.textHeight(shadow, scale) * 16 / 9.0 * iconScale;
    }

    private static double iconsWidth(HudRenderer r, List<Icon> icons, boolean shadow, double scale, double iconScale) {
        double px = iconPx(r, shadow, scale, iconScale), gap = px / 8;
        double w = 0;
        for (Icon i : icons) w += px + gap + r.textWidth(i.text(), shadow, scale) + 3 * gap;
        return Math.max(0, w - 3 * gap);
    }

    /**
     * An item exactly at x, y, scale times 16px. Not HudRenderer.item: that scales first and then rounds the position
     * down to whole scaled pixels, which moves the icon up to a scaled pixel up (onto the bar above it).
     */
    private static void item(HudRenderer r, net.minecraft.world.item.ItemStack stack, double x, double y, float scale) {
        var g = r.graphics;
        g.pose().pushMatrix();
        g.pose().translate((float) x, (float) y);
        g.pose().scale(scale, scale);
        g.item(stack, 0, 0);
        g.itemDecorations(net.minecraft.client.Minecraft.getInstance().font, stack, 0, 0, null);
        g.pose().popMatrix();
    }

    public boolean isEmpty() {
        return rows.isEmpty();
    }

    /** The "alignment" setting every Mining Master HUD element has. */
    public static Setting<Alignment> alignmentSetting(SettingGroup group) {
        return group.add(new EnumSetting.Builder<Alignment>()
            .name("alignment")
            .description("Which side the lines line up on. Auto = the side of the screen the element is on, so it grows away from that edge.")
            .defaultValue(Alignment.Auto)
            .build());
    }

    /** Draws the rows at the element's position and sets its size. */
    public void draw(HudElement e, HudRenderer r, boolean shadow, double scale, Alignment align) {
        double lineH = r.textHeight(shadow, scale);
        double barH = Math.max(1, 2 * scale);
        double width = 0;
        boolean bars = false;
        for (Row row : rows) {
            if (row.text() != null) width = Math.max(width, r.textWidth(row.text(), shadow, scale));
            else if (row.segs() != null) width = Math.max(width, segsWidth(r, row.segs(), shadow, scale));
            else if (row.icons() != null) width = Math.max(width, iconsWidth(r, row.icons(), shadow, scale, row.iconScale()));
            else bars = true;
        }
        if (bars) width = Math.max(width, 60 * scale);
        double y = e.y;
        for (Row row : rows) {
            if (row.text() != null) {
                double w = r.textWidth(row.text(), shadow, scale);
                r.text(row.text(), e.x + e.box.alignX(width, w, align), y, row.color(), shadow, scale);
                y += lineH + 1;
            } else if (row.segs() != null) {
                double x = e.x + e.box.alignX(width, segsWidth(r, row.segs(), shadow, scale), align);
                for (Seg sg : row.segs()) {
                    r.text(sg.text(), x, y, sg.color(), shadow, scale);
                    x += r.textWidth(sg.text(), shadow, scale);
                }
                y += lineH + 1;
            } else if (row.icons() != null) {
                double iconH = iconPx(r, shadow, scale, row.iconScale()), gap = iconH / 8;
                double x = e.x + e.box.alignX(width, iconsWidth(r, row.icons(), shadow, scale, row.iconScale()), align);
                for (Icon i : row.icons()) {
                    if (i.stack() != null) item(r, i.stack(), x, y, (float) (iconH / 16));
                    else r.text("?", x + (iconH - r.textWidth("?", shadow, scale)) / 2, y + (iconH - lineH) / 2, new Color(255, 85, 255), shadow, scale);
                    x += iconH + gap;
                    r.text(i.text(), x, y + (iconH - lineH) / 2, i.color(), shadow, scale);
                    x += r.textWidth(i.text(), shadow, scale) + 3 * gap;
                }
                y += iconH + 2;
            } else {
                r.quad(e.x, y, width, barH, BAR_BG);
                r.quad(e.x, y, width * row.bar(), barH, row.barColor());
                y += barH + 2;
            }
        }
        e.setSize(width, Math.max(lineH, y - e.y - 1));
    }
}
