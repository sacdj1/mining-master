package com.sacdj.reachthrough.hud;

import com.mojang.blaze3d.platform.InputConstants;
import meteordevelopment.meteorclient.settings.KeybindSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.hud.Hud;
import meteordevelopment.meteorclient.utils.misc.Keybind;

/** Adds "free-move-key" to Asteroid's HUD settings: hold it while dragging HUD elements to turn snapping off. */
public final class HudFreeMove {
    private static Setting<Keybind> key;

    private HudFreeMove() {}

    public static void install() {
        Hud hud = Hud.get();
        if (hud == null) return;
        SettingGroup g = hud.settings.createGroup("Free Move");
        key = g.add(new KeybindSetting.Builder()
            .name("free-move-key")
            .description("Hold while dragging HUD elements in the editor: no snapping/magnetising to other elements or the screen edges.")
            .defaultValue(Keybind.fromKey(InputConstants.getKey("key.keyboard.left.alt")))
            .build()
        );
    }

    /** Checked by the HUD editor mixin. */
    public static boolean held() {
        if (key == null || !key.get().isSet()) return false;
        Keybind k = key.get();
        return k.isKey() ? InputConstants.isKeyDown(k.getValue()) : k.isPressed();
    }
}
