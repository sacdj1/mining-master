package com.sacdj.reachthrough;

import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.misc.InventoryTweaks;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/**
 * Takes the automatic parts out of Asteroid's Inventory Tweaks: Auto Extract, Auto Insert, Auto Drop and the
 * Extract / Insert buttons. Their setting groups are removed from the GUI (so a saved config can't turn them back
 * on either) and their switches are kept off. Sorting, Anti Drop, mouse-drag moving and bundle scrolling stay.
 */
public final class InventoryTweaksLimits {
    private static final String[] GROUP_FIELDS = {"sgAutoDrop", "sgStealDump", "sgAutoSteal"};
    private static final String[] OFF_FIELDS = {"autoSteal", "autoDump", "buttons", "stealDrop"};
    private static InventoryTweaks module;

    private InventoryTweaksLimits() {}

    public static void install() {
        module = Modules.get().get(InventoryTweaks.class);
        if (module == null) return;
        try {
            for (String f : GROUP_FIELDS) {
                SettingGroup g = (SettingGroup) field(f).get(module);
                module.settings.groups.remove(g);
            }
        } catch (ReflectiveOperationException ignored) {
        }
        tick();
    }

    /** Every tick: keeps the removed features switched off. */
    @SuppressWarnings("unchecked")
    public static void tick() {
        if (module == null) return;
        try {
            for (String f : OFF_FIELDS) {
                Setting<Boolean> s = (Setting<Boolean>) field(f).get(module);
                if (s.get()) s.set(false);
            }
        } catch (ReflectiveOperationException ignored) {
        }
        if (!module.autoDropItems.get().isEmpty()) module.autoDropItems.set(new ArrayList<>(List.of()));
    }

    private static Field field(String name) throws NoSuchFieldException {
        Field f = InventoryTweaks.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
}
