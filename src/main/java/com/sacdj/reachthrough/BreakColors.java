package com.sacdj.reachthrough;

import meteordevelopment.meteorclient.settings.ColorSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.render.BreakIndicators;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;

/**
 * Break Indicators colour modes: Asteroid only fades start → end. ThreeColors adds a middle colour (start → middle at
 * half broken → end), Rainbow slides the hue through the spectrum as the block breaks (and can also cycle over time).
 * Applied in AsteroidBreakIndicatorsMixin on the box colours, before OverlayColors.
 */
public final class BreakColors {
    private BreakColors() {}

    public enum Mode { StartEnd, ThreeColors, Rainbow }

    private static Setting<Mode> mode;
    private static Setting<SettingColor> midSide, midLine;
    private static Setting<Double> hueFrom, hueTo, saturation, brightness, cycle;
    private static Setting<SettingColor> startSide, startLine, endSide, endLine;

    /** Break progress of the block being drawn (0 to 1), set by BreakIndicatorsNoEsp.renderBlock. */
    public static double progress;

    @SuppressWarnings("unchecked")
    public static void install() {
        BreakIndicators bi = Modules.get().get(BreakIndicators.class);
        if (bi == null) return;
        startSide = (Setting<SettingColor>) bi.settings.get("start-side-color");
        startLine = (Setting<SettingColor>) bi.settings.get("start-line-color");
        endSide = (Setting<SettingColor>) bi.settings.get("end-side-color");
        endLine = (Setting<SettingColor>) bi.settings.get("end-line-color");
        SettingGroup g = bi.settings.createGroup("Colour Mode");
        mode = g.add(new EnumSetting.Builder<Mode>()
            .name("color-mode")
            .description("StartEnd: Asteroid's fade from the start to the end colours. ThreeColors: start, then the middle colours at half broken, then end. Rainbow: the hue slides through the colours as the block breaks.")
            .defaultValue(Mode.StartEnd)
            .build());
        midSide = g.add(new ColorSetting.Builder()
            .name("middle-side-color")
            .description("The side colour at half broken.")
            .defaultValue(new SettingColor(255, 200, 0, 60))
            .visible(() -> mode.get() == Mode.ThreeColors)
            .build());
        midLine = g.add(new ColorSetting.Builder()
            .name("middle-line-color")
            .description("The line colour at half broken.")
            .defaultValue(new SettingColor(255, 200, 0, 255))
            .visible(() -> mode.get() == Mode.ThreeColors)
            .build());
        hueFrom = g.add(new DoubleSetting.Builder()
            .name("rainbow-start-hue")
            .description("Hue (degrees) when you start breaking: 0 red, 60 yellow, 120 green, 180 cyan, 240 blue, 300 pink.")
            .defaultValue(0).range(0, 720).sliderRange(0, 360)
            .visible(() -> mode.get() == Mode.Rainbow)
            .build());
        hueTo = g.add(new DoubleSetting.Builder()
            .name("rainbow-end-hue")
            .description("Hue (degrees) when the block breaks. 360 = all the way round, back to red. Lower than the start hue goes the other way.")
            .defaultValue(300).range(0, 720).sliderRange(0, 360)
            .visible(() -> mode.get() == Mode.Rainbow)
            .build());
        saturation = g.add(new DoubleSetting.Builder()
            .name("rainbow-saturation")
            .defaultValue(1).range(0, 1).sliderRange(0, 1)
            .visible(() -> mode.get() == Mode.Rainbow)
            .build());
        brightness = g.add(new DoubleSetting.Builder()
            .name("rainbow-brightness")
            .defaultValue(1).range(0, 1).sliderRange(0, 1)
            .visible(() -> mode.get() == Mode.Rainbow)
            .build());
        cycle = g.add(new DoubleSetting.Builder()
            .name("rainbow-cycle")
            .description("Also turn the hue over time, in degrees per second (0 = only by break progress).")
            .defaultValue(0).range(0, 1080).sliderRange(0, 360)
            .visible(() -> mode.get() == Mode.Rainbow)
            .build());
    }

    /** The colour for one of the box's colours (sides or lines), or c unchanged in StartEnd mode. */
    public static Color apply(Color c, boolean side) {
        if (mode == null || c == null || mode.get() == Mode.StartEnd || startSide == null) return c;
        double p = Math.max(0, Math.min(1, progress));
        Color start = side ? startSide.get() : startLine.get(), end = side ? endSide.get() : endLine.get();
        if (mode.get() == Mode.ThreeColors) {
            Color mid = side ? midSide.get() : midLine.get();
            return p < 0.5 ? lerp(start, mid, p * 2) : lerp(mid, end, (p - 0.5) * 2);
        }
        double hue = hueFrom.get() + (hueTo.get() - hueFrom.get()) * p + cycle.get() * (System.currentTimeMillis() % 3_600_000L) / 1000.0;
        int rgb = java.awt.Color.HSBtoRGB((float) (((hue % 360) + 360) % 360 / 360.0), saturation.get().floatValue(), brightness.get().floatValue());
        int a = (int) Math.round(start.a + (end.a - start.a) * p);
        return new Color((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255, a);
    }

    private static Color lerp(Color a, Color b, double t) {
        return new Color(mix(a.r, b.r, t), mix(a.g, b.g, t), mix(a.b, b.b, t), mix(a.a, b.a, t));
    }

    private static int mix(int a, int b, double t) {
        return (int) Math.round(a + (b - a) * t);
    }
}
