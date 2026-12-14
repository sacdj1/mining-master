package com.sacdj.reachthrough;

import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.misc.InventoryTweaks;

import java.lang.reflect.Field;
import java.util.Objects;

/**
 * Different DEFAULTS for some of Asteroid's own settings. Only defaults change: a value someone picked is saved and
 * kept, and "reset" goes back to the default set here.
 *  - Inventory Tweaks: inventory-buttons (the Extract / Insert buttons in container menus) off.
 */
public final class AsteroidDefaults {
    private AsteroidDefaults() {}

    /** From onInitialize (modules exist, saved settings aren't loaded yet). */
    public static void install() {
        Modules mods = Modules.get();
        if (mods == null) return;
        Module tweaks = mods.get(InventoryTweaks.class);
        if (tweaks != null) setDefault(tweaks.settings.get("inventory-buttons"), false);
    }

    /** New default; the current value follows if it was still the old default. */
    @SuppressWarnings("unchecked")
    private static <T> void setDefault(Setting<?> setting, T value) {
        if (setting == null) return;
        Setting<T> s = (Setting<T>) setting;
        boolean untouched = Objects.equals(s.get(), s.getDefaultValue());
        try {
            Field f = Setting.class.getDeclaredField("defaultValue");
            f.setAccessible(true);
            f.set(s, value);
            if (untouched) s.reset();
        } catch (ReflectiveOperationException | RuntimeException e) {
            if (untouched) s.set(value); // can't move the default: at least start with the value
        }
    }
}
