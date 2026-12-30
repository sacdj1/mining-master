package com.sacdj.reachthrough;

import meteordevelopment.meteorclient.systems.modules.Category;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.misc.BetterChat;
import meteordevelopment.meteorclient.systems.modules.misc.InventoryTweaks;
import meteordevelopment.meteorclient.systems.modules.player.AutoClicker;
import meteordevelopment.meteorclient.systems.modules.render.BlockSelection;
import meteordevelopment.meteorclient.systems.modules.render.BreakIndicators;
import meteordevelopment.meteorclient.systems.modules.render.Freecam;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;

/**
 * "Modified": Asteroid's own modules that Mining Master changes (extra settings, removed features, plot locks) are
 * moved out of their usual categories into this one, so it's clear which ones don't behave like stock Asteroid.
 */
public final class ModifiedCategory {
    public static final Category MODIFIED = new Category("Modified");

    @SuppressWarnings("unchecked")
    private static final List<Class<? extends Module>> MODULES = List.of(
        BreakIndicators.class, AutoClicker.class, InventoryTweaks.class, BetterChat.class,
        meteordevelopment.meteorclient.systems.modules.render.CameraTweaks.class, BlockSelection.class,
        meteordevelopment.meteorclient.systems.modules.misc.Annoyances.class);

    private ModifiedCategory() {}

    /** One of Asteroid's own modules that Mining Master changes. */
    public static boolean isModified(Module m) {
        for (Class<? extends Module> c : MODULES) if (c.isInstance(m)) return true;
        return false;
    }

    /** After all modules exist (onInitialize). */
    @SuppressWarnings("unchecked")
    public static void install() {
        Modules mods = Modules.get();
        if (mods == null) return;
        try {
            Field groupsField = Modules.class.getDeclaredField("groups");
            groupsField.setAccessible(true);
            Map<Category, List<Module>> groups = (Map<Category, List<Module>>) groupsField.get(mods);
            Field catField = Module.class.getDeclaredField("category");
            catField.setAccessible(true);
            // Freecam is turned off in this build: not listed in any category.
            Module fc = mods.get(Freecam.class);
            if (fc != null) for (List<Module> g : groups.values()) g.remove(fc);
            for (Class<? extends Module> c : MODULES) {
                Module m = mods.get(c);
                if (m == null || m.category == MODIFIED) continue;
                List<Module> old = groups.get(m.category);
                if (old != null) old.remove(m);
                catField.set(m, MODIFIED);
                groups.computeIfAbsent(MODIFIED, k -> new java.util.ArrayList<>()).add(m);
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger("Mining Master").warn("Couldn't move modified modules to their category: {}", e.toString());
        }
    }
}
