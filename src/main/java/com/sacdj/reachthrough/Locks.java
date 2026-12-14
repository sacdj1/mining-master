package com.sacdj.reachthrough;

import meteordevelopment.meteorclient.systems.modules.Category;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import net.fabricmc.loader.api.FabricLoader;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Properties;

/**
 * .dev shows/hides the dev category (Mining Master Dev: debugging tools). While hidden, its modules are gone
 * from the GUI, search, module commands and suggestions, and can't be switched on. Some of Asteroid's own
 * modules (Nametags, Tracers, Xray, Block ESP, Middle Click Extra, Discord Presence, Auto Tool) are always hidden
 * like that. Saved in
 * mining-master/locks.properties.
 */
public final class Locks {
    private static final Path FILE = FabricLoader.getInstance().getGameDir().resolve("mining-master").resolve("locks.properties");

    private static boolean loaded, dev;

    private Locks() {}

    public static boolean devUnlocked() { load(); return dev; }

    public static boolean isLocked(Module m) {
        if (m == null) return false;
        // Asteroid modules left out of this build.
        if (m instanceof meteordevelopment.meteorclient.systems.modules.render.Nametags
            || m instanceof meteordevelopment.meteorclient.systems.modules.render.Tracers
            || m instanceof meteordevelopment.meteorclient.systems.modules.render.Xray
            || m instanceof meteordevelopment.meteorclient.systems.modules.render.blockesp.BlockESP
            || m instanceof meteordevelopment.meteorclient.systems.modules.player.MiddleClickExtra
            || m instanceof meteordevelopment.meteorclient.systems.modules.misc.DiscordPresence // Discord RPC replaces it
            || m instanceof meteordevelopment.meteorclient.systems.modules.player.AutoTool) return true;
        load();
        return !dev && m.category == ReachThroughAddon.DEV_CATEGORY;
    }

    public static boolean isLocked(Category c) {
        load();
        return !dev && c == ReachThroughAddon.DEV_CATEGORY;
    }

    public static <T extends Module> List<T> visible(Collection<T> modules) {
        List<T> out = new ArrayList<>(modules.size());
        for (T m : modules) if (!isLocked(m)) out.add(m);
        return out;
    }

    public static boolean toggleDev() {
        load();
        dev = !dev;
        save();
        if (!dev) disableLocked();
        return dev;
    }

    /** Turns off anything that just became hidden. Returns how many. */
    public static int disableLocked() {
        Modules mods = Modules.get();
        if (mods == null) return 0;
        int n = 0;
        for (Module m : new ArrayList<>(mods.getActive())) {
            if (isLocked(m)) { m.toggle(); n++; }
        }
        return n;
    }

    private static void load() {
        if (loaded) return;
        loaded = true;
        if (!Files.exists(FILE)) return;
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(FILE)) {
            p.load(in);
        } catch (Exception e) {
            return;
        }
        dev = "1".equals(p.getProperty("dev"));
    }

    private static void save() {
        Properties p = new Properties();
        p.setProperty("dev", dev ? "1" : "0");
        try {
            Files.createDirectories(FILE.getParent());
            try (OutputStream out = Files.newOutputStream(FILE)) {
                p.store(out, "Mining Master - use .dev in game");
            }
        } catch (Exception ignored) {}
    }
}
