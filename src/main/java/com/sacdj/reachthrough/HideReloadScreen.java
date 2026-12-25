package com.sacdj.reachthrough;

import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.misc.Annoyances;
import net.minecraft.client.Minecraft;

/** Annoyances: hide-reload-screen - no resource reload screen while you're in a world (e.g. a server's resource pack loading). */
public final class HideReloadScreen {
    private static Annoyances annoyances;
    private static Setting<Boolean> hide;

    private HideReloadScreen() {}

    public static void install() {
        if (hide != null) return;
        annoyances = Modules.get().get(Annoyances.class);
        if (annoyances == null) return;
        hide = annoyances.settings.getDefaultGroup().add(new BoolSetting.Builder()
            .name("hide-reload-screen")
            .description("While you're in a world, resources (e.g. a server's resource pack) reload without the loading screen: you keep seeing the game. The game may stutter for a moment instead. The start-up loading screen stays.")
            .defaultValue(true)
            .build());
    }

    /** From LoadingOverlayMixin: skip drawing this reload screen? */
    public static boolean active() {
        return hide != null && annoyances != null && annoyances.isActive() && hide.get() && Minecraft.getInstance().level != null;
    }
}
