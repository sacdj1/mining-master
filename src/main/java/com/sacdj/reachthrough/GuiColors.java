package com.sacdj.reachthrough;

import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.GuiThemes;
import meteordevelopment.meteorclient.gui.themes.meteor.MeteorGuiTheme;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;

/**
 * Mining Master's GUI colours (green accent, orange checkboxes, dark green-grey module background, so the green accent stands out on it) as the theme's
 * DEFAULTS, not as saved values. A fresh install starts with them. Anyone can still change them in the GUI
 * settings, and what they pick is saved and kept as usual. "Reset" goes back to these colours.
 */
public final class GuiColors {
    private static boolean done;

    private GuiColors() {}

    /** From onInitialize, and every tick until the theme exists (cheap no-op after that). */
    public static void install() {
        if (done) return;
        GuiTheme t = GuiThemes.get();
        if (!(t instanceof MeteorGuiTheme theme)) return;
        done = true;
        setDefault(theme.accentColor, 59, 160, 45, 255);
        setDefault(theme.checkboxColor, 255, 178, 51, 255);
        setDefault(theme.moduleBackground, 40, 60, 30, 255, 153, 180, 68);
    }

    /** New default; the current value follows only if it was still the old default (never a colour someone picked). */
    private static void setDefault(Setting<SettingColor> s, int r, int g, int b, int a) {
        setDefault(s, r, g, b, a, -1, -1, -1);
    }

    /** Same, and a value still equal to an OLD Mining Master default (or, r0 g0 b0) also moves to the new one. */
    private static void setDefault(Setting<SettingColor> s, int r, int g, int b, int a, int r0, int g0, int b0) {
        SettingColor def = s.getDefaultValue();
        SettingColor cur = s.get();
        boolean untouched = cur.equals(def) || (cur.r == r0 && cur.g == g0 && cur.b == b0);
        def.r = r;
        def.g = g;
        def.b = b;
        def.a = a;
        def.rainbow = false;
        if (untouched) s.reset();
    }
}
