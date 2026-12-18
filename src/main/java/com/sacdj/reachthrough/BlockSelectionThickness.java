package com.sacdj.reachthrough;

import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.render.BlockSelection;

/** Asteroid's Block Selection gets a line-thickness setting (drawn by BlockSelectionMixin with ThickBox). */
public final class BlockSelectionThickness {
    private static Setting<Double> thickness;

    private BlockSelectionThickness() {}

    public static void install() {
        BlockSelection bs = Modules.get().get(BlockSelection.class);
        if (bs == null) return;
        thickness = bs.settings.getDefaultGroup().add(new DoubleSetting.Builder()
            .name("line-thickness")
            .description("Outline thickness in blocks (0.0625 = one texture pixel). 0 = the normal thin 1-pixel lines.")
            .defaultValue(0)
            .min(0)
            .sliderRange(0, 0.15)
            .decimalPlaces(3)
            .build());
    }

    public static double get() {
        return thickness == null ? 0 : thickness.get();
    }
}
