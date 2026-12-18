package com.sacdj.reachthrough;

import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Modules that start switched on: each is turned on ONCE per install (after the config has loaded), then a marker
 * in mining-master/ remembers it, so turning it off later sticks.
 */
public final class DefaultOn {
    private static final String[] MODULES = {"discord-rpc", "mine-area", "gui-helpers", "module-marks"};
    private static boolean done;

    private DefaultOn() {}

    /** Every tick; does its work once, when the title screen or a world is up (configs are loaded by then). */
    public static void tick() {
        if (done) return;
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.gui.screen() instanceof TitleScreen) && mc.level == null) return;
        Modules mods = Modules.get();
        if (mods == null) return;
        done = true;
        com.sacdj.reachthrough.modules.GuiHelpers.migrate();
        com.sacdj.reachthrough.modules.MineArea.onceDefaults();
        Notices.addHudOnce();
        for (String name : MODULES) {
            Module m = mods.get(name);
            if (m == null) continue;
            Path marker = FabricLoader.getInstance().getGameDir().resolve("mining-master").resolve(name + "-default-on");
            if (Files.exists(marker)) continue;
            try {
                Files.createDirectories(marker.getParent());
                Files.writeString(marker, name + " was turned on once by default. Delete this file to have it turned on again next launch.\n");
            } catch (java.io.IOException e) {
                continue; // can't remember it: don't keep forcing it on
            }
            if (!m.isActive()) m.toggle();
        }
    }
}
