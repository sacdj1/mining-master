package com.sacdj.reachthrough;

import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.config.Config;
import meteordevelopment.meteorclient.utils.render.color.Color;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;

/**
 * Overlay colours that keep apart: every block overlay (Break Indicators, Block Highlight, Block Selection, the boots
 * and Snowball areas) says which colour it draws on which block this frame. When a later one would draw a similar
 * colour on a block that already has one (two blues on top of each other), its colour is shifted (hue turned, or
 * inverted) so both still show. Settings in Asteroid's Config screen.
 */
public final class OverlayColors {
    public enum Mode { HueShift, Invert }

    private static Setting<Boolean> enabled;
    private static Setting<Mode> mode;
    private static Setting<Integer> shift, similar;

    private record Claim(String owner, float hue) {}

    /** Block (BlockPos.asLong) -> the colours drawn on it this frame. */
    private static final it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<List<Claim>> CLAIMS = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();

    private OverlayColors() {}

    public static void install() {
        if (enabled != null) return;
        SettingGroup g = Config.get().settings.createGroup("Mining Master: Overlay Colours");
        enabled = g.add(new BoolSetting.Builder()
            .name("keep-overlay-colours-apart")
            .description("When two block overlays (break overlay, Block Highlight, Block Selection, Snow / Grass Boots, Snowball) would draw similar colours on the same block, the one drawn later gets a shifted colour so both stay visible. Off by default: the colours you picked are left alone.")
            .defaultValue(false)
            .build());
        mode = g.add(new EnumSetting.Builder<Mode>()
            .name("overlay-shift-mode")
            .description("HueShift = turn the colour round the colour wheel (keeps its brightness). Invert = the opposite colour (255 - each channel).")
            .defaultValue(Mode.HueShift)
            .visible(enabled::get)
            .build());
        shift = g.add(new IntSetting.Builder()
            .name("overlay-hue-shift")
            .description("HueShift: how far to turn the hue, in degrees (180 = the complementary colour).")
            .defaultValue(180)
            .range(30, 330)
            .sliderRange(30, 330)
            .visible(() -> enabled.get() && mode.get() == Mode.HueShift)
            .build());
        similar = g.add(new IntSetting.Builder()
            .name("overlay-similar-within")
            .description("Two colours count as the same when their hues are this close (degrees). Greys and near-whites are compared by brightness.")
            .defaultValue(40)
            .range(5, 120)
            .sliderRange(10, 90)
            .visible(enabled::get)
            .build());
    }

    /** Start of each frame's 3D render: forget last frame's colours. */
    public static void frame() {
        CLAIMS.clear();
    }

    public static Color adjust(BlockPos pos, String owner, Color c) {
        return pos == null ? c : adjust(pos.asLong(), owner, c);
    }

    /**
     * The colour this overlay should draw on this block: c itself, or a shifted c when another overlay already drew a
     * similar colour there this frame. Calls from the same overlay (its fill, its lines, each face) never clash.
     */
    public static Color adjust(long pos, String owner, Color c) {
        if (enabled == null || !enabled.get() || c == null || c.a == 0) return c;
        float[] hsb = java.awt.Color.RGBtoHSB(c.r, c.g, c.b, null);
        float key = key(hsb);
        List<Claim> list = CLAIMS.get(pos);
        if (list == null) {
            list = new ArrayList<>(2);
            CLAIMS.put(pos, list);
        }
        Color out = c;
        for (Claim cl : list) {
            if (cl.owner().equals(owner)) return c; // this overlay already settled its colour here (keep it the same)
            if (close(cl.hue(), key)) {
                out = shifted(c, hsb);
                key = key(java.awt.Color.RGBtoHSB(out.r, out.g, out.b, null));
                break;
            }
        }
        list.add(new Claim(owner, key));
        return out;
    }

    /** Hue in [0, 1) for colourful colours; greys get 10 + brightness, so they only clash with greys of like brightness. */
    private static float key(float[] hsb) {
        return hsb[1] < 0.15f ? 10 + hsb[2] : hsb[0];
    }

    private static boolean close(float a, float b) {
        if (a >= 10 || b >= 10) return a >= 10 && b >= 10 && Math.abs(a - b) < 0.25f;
        float d = Math.abs(a - b);
        d = Math.min(d, 1 - d);
        return d * 360 < similar.get();
    }

    private static Color shifted(Color c, float[] hsb) {
        if (mode.get() == Mode.Invert || hsb[1] < 0.15f) return new Color(255 - c.r, 255 - c.g, 255 - c.b, c.a);
        int rgb = java.awt.Color.HSBtoRGB((hsb[0] + shift.get() / 360f) % 1f, hsb[1], hsb[2]);
        return new Color((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255, c.a);
    }
}
