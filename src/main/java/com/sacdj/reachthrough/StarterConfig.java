package com.sacdj.reachthrough;

import meteordevelopment.meteorclient.systems.hud.Hud;
import net.fabricmc.loader.api.FabricLoader;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * On a fresh Asteroid install (no config/asteroid/modules.nbt yet), starts from the Mining Masters setup: module
 * settings and chat keys come from the bundled starter files, and the HUD starts hidden. An existing Asteroid config is
 * never touched. Runs from the addon's onInitialize, which Asteroid calls before it loads its config.
 */
public final class StarterConfig {
    private static final String[] FILES = { "modules.nbt", "macros.nbt" };
    private static boolean hideHud;

    private StarterConfig() {}

    public static void install() {
        Path dir = FabricLoader.getInstance().getConfigDir().resolve("asteroid");
        if (Files.exists(dir.resolve("modules.nbt"))) return;
        try {
            Files.createDirectories(dir);
            for (String f : FILES) {
                Path target = dir.resolve(f);
                if (Files.exists(target)) continue;
                try (InputStream in = StarterConfig.class.getResourceAsStream("/assets/reachthrough/starter/" + f)) {
                    if (in != null) Files.copy(in, target);
                }
            }
            hideHud = true;
        } catch (Exception e) {
            org.slf4j.LoggerFactory.getLogger("Mining Master").warn("Couldn't write the starter config", e);
        }
    }

    /** Called every tick (after Asteroid has loaded its config). */
    public static void tick() {
        if (!hideHud) return;
        Hud hud = Hud.get();
        if (hud == null) return;
        hud.active = false;
        hideHud = false;
    }
}
