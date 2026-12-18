package com.sacdj.reachthrough.hud;

import com.sacdj.reachthrough.alerts.AlertOutput;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.hud.HudElement;
import meteordevelopment.meteorclient.systems.hud.HudElementInfo;
import meteordevelopment.meteorclient.systems.hud.HudRenderer;
import meteordevelopment.meteorclient.utils.render.color.Color;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Recent Alerts with HUD text on: the matched text in its own colours, each for its rule's HUD text seconds. */
public class AlertsHud extends HudElement {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Double> scale = sgGeneral.add(new DoubleSetting.Builder()
        .name("scale")
        .defaultValue(1.5)
        .min(0.5)
        .sliderRange(0.5, 4)
        .build());

    private final Setting<Integer> maxLines = sgGeneral.add(new IntSetting.Builder()
        .name("max-lines")
        .description("Most alerts shown at once; the oldest go first.")
        .defaultValue(5)
        .min(1)
        .sliderRange(1, 15)
        .build());

    private final Setting<Boolean> newestOnTop = sgGeneral.add(new BoolSetting.Builder()
        .name("newest-on-top")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> fade = sgGeneral.add(new BoolSetting.Builder()
        .name("fade-out")
        .description("Fade each line out over its last half second.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> shadow = sgGeneral.add(new BoolSetting.Builder()
        .name("shadow")
        .defaultValue(true)
        .build());

    public AlertsHud(HudElementInfo<?> info) {
        super(info);
    }

    @Override
    public void render(HudRenderer r) {
        List<AlertOutput.HudEntry> all = AlertOutput.hudEntries();
        List<AlertOutput.HudEntry> shown = new ArrayList<>(all.subList(Math.max(0, all.size() - maxLines.get()), all.size()));
        if (newestOnTop.get()) java.util.Collections.reverse(shown);
        if (shown.isEmpty() && isInEditor()) shown.add(new AlertOutput.HudEntry(Component.literal("Alerts"), System.currentTimeMillis(), 10_000));
        if (shown.isEmpty()) {
            setSize(0, 0);
            return;
        }
        double s = scale.get();
        double lh = r.textHeight(shadow.get(), s) + 2 * s;
        double maxW = 0;
        long now = System.currentTimeMillis();
        for (int i = 0; i < shown.size(); i++) {
            AlertOutput.HudEntry e = shown.get(i);
            long left = e.addedAt() + e.durationMs() - now;
            int alpha = fade.get() && left < 500 ? (int) Math.max(20, 255 * left / 500.0) : 255;
            double cx = x, cy = y + i * lh;
            for (Segment seg : segments(e.text())) {
                Color c = new Color((seg.rgb >> 16) & 0xFF, (seg.rgb >> 8) & 0xFF, seg.rgb & 0xFF, alpha);
                r.text(seg.text, cx, cy, c, shadow.get(), s);
                cx += r.textWidth(seg.text, shadow.get(), s);
            }
            maxW = Math.max(maxW, cx - x);
        }
        setSize(maxW, shown.size() * lh);
    }

    private record Segment(String text, int rgb) {}

    private static List<Segment> segments(Component text) {
        List<Segment> out = new ArrayList<>();
        text.visit((Style style, String str) -> {
            if (!str.isEmpty()) {
                TextColor tc = style.getColor();
                out.add(new Segment(str, 0xFF000000 | (tc == null ? 0xFFFFFF : tc.getValue())));
            }
            return Optional.empty();
        }, Style.EMPTY);
        return out;
    }
}
