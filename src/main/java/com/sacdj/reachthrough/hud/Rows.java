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
    private record Row(String text, Color color, double bar, Color barColor) {}

    private static final Color BAR_BG = new Color(0, 0, 0, 160);
    private final List<Row> rows = new ArrayList<>();

    public Rows text(String text, Color color) {
        rows.add(new Row(text, color, 0, null));
        return this;
    }

    /** A thin bar across the element's full width, filled to progress (0..1). */
    public Rows bar(double progress, Color color) {
        rows.add(new Row(null, null, Math.max(0, Math.min(1, progress)), color));
        return this;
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
            else bars = true;
        }
        if (bars) width = Math.max(width, 60 * scale);
        double y = e.y;
        for (Row row : rows) {
            if (row.text() != null) {
                double w = r.textWidth(row.text(), shadow, scale);
                r.text(row.text(), e.x + e.box.alignX(width, w, align), y, row.color(), shadow, scale);
                y += lineH + 1;
            } else {
                r.quad(e.x, y, width, barH, BAR_BG);
                r.quad(e.x, y, width * row.bar(), barH, row.barColor());
                y += barH + 2;
            }
        }
        e.setSize(width, Math.max(lineH, y - e.y - 1));
    }
}
