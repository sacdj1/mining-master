package com.sacdj.reachthrough;

import meteordevelopment.meteorclient.gui.tabs.Tab;
import meteordevelopment.meteorclient.gui.tabs.Tabs;
import meteordevelopment.meteorclient.gui.tabs.builtin.MacrosTab;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.render.CameraTweaks;

import java.lang.reflect.Field;

/**
 * Small changes to Asteroid itself: Camera Tweaks can't clip the third-person camera through blocks (the setting
 * is taken out and kept off), and the Macros tab is called Chat Keys.
 */
public final class PublicTweaks {
    private static Setting<Boolean> clip;
    private static boolean tabRenamed;

    private PublicTweaks() {}

    @SuppressWarnings("unchecked")
    public static void install() {
        CameraTweaks ct = Modules.get().get(CameraTweaks.class);
        if (ct == null) return;
        try {
            Field f = CameraTweaks.class.getDeclaredField("clip");
            f.setAccessible(true);
            clip = (Setting<Boolean>) f.get(ct);
        } catch (ReflectiveOperationException ignored) {
        }
        for (var g : ct.settings) {
            var it = g.iterator();
            while (it.hasNext()) if (it.next().name.equals("clip")) it.remove();
        }
        tick();
    }

    /** Every tick: clip stays off; the Macros tab gets its new name once the tabs exist. */
    public static void tick() {
        if (clip != null && clip.get()) clip.set(false);
        if (!tabRenamed) {
            try {
                for (Tab t : Tabs.get()) {
                    if (!(t instanceof MacrosTab)) continue;
                    Field name = Tab.class.getDeclaredField("name");
                    name.setAccessible(true);
                    name.set(t, "Chat Keys");
                    tabRenamed = true;
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                tabRenamed = true; // don't keep trying
            }
        }
    }
}
