package com.sacdj.reachthrough;

import com.sacdj.reachthrough.modules.Works;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.StringSetting;
import meteordevelopment.meteorclient.systems.config.Config;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;

import java.util.HashMap;
import java.util.Map;

/**
 * Module marks, in Asteroid's Config screen (like VL+'s origin symbols), not a module: a module switched on in the
 * main menu never runs its onActivate, so the old Module Marks module looked on but never marked anything.
 * Marks say where a module works (@Works) and whether Mining Master changed it. Applied at startup, re-applied every
 * second (so nothing that resets a title wins) and straight away when a setting changes.
 */
public final class ModuleMarks {
    private static Setting<Boolean> show;
    private static Setting<String> pickaxe, fire, allowed, modified;
    /** Module name -> its title without any mark. */
    private static final Map<String, String> BASE = new HashMap<>();
    /** Module name -> the title we last set, to notice when something else changed it. */
    private static final Map<String, String> APPLIED = new HashMap<>();
    private static int ticks;

    private ModuleMarks() {}

    public static void install() {
        if (show != null) return;
        SettingGroup g = Config.get().settings.createGroup("Mining Master: Module Marks");
        show = g.add(new BoolSetting.Builder()
            .name("show-module-marks")
            .description("Mark module titles with where they work and whether Mining Master changed them.")
            .defaultValue(true)
            .onChanged(v -> changed())
            .build());
        String fontNote = " Stick to plain symbols (Dingbats such as ✦ ✔ ✎): emoji and Miscellaneous Symbols (⛏ 🔥) can blank out the whole title with Asteroid's custom font.";
        pickaxe = g.add(new StringSetting.Builder()
            .name("mining-masters-mark")
            .description("Before modules that only work on Mining Masters." + fontNote)
            .defaultValue("✦")
            .visible(show::get)
            .onChanged(v -> changed())
            .build());
        fire = g.add(new StringSetting.Builder()
            .name("diamondfire-mark")
            .description("Before modules that only work on DiamondFire (any plot)." + fontNote)
            .defaultValue("✹")
            .visible(show::get)
            .onChanged(v -> changed())
            .build());
        allowed = g.add(new StringSetting.Builder()
            .name("works-on-mining-masters-mark")
            .description("Before modules that work on Mining Masters: Asteroid modules it doesn't block as cheats, and Mining Master's own modules that work anywhere. Empty = off.")
            .defaultValue("✔")
            .visible(show::get)
            .onChanged(v -> changed())
            .build());
        modified = g.add(new StringSetting.Builder()
            .name("modified-mark")
            .description("Before Asteroid modules that Mining Master changes (the Modified category). Empty = off.")
            .defaultValue("✎")
            .visible(show::get)
            .onChanged(v -> changed())
            .build());
    }

    private static void changed() {
        apply();
        try {
            Config.get().save(); // straight away, not only on a clean exit
        } catch (Exception ignored) {
        }
    }

    /** Every tick (title screen included): re-applies the marks once a second. */
    public static void tick() {
        if (++ticks % 20 == 0) apply();
    }

    private static String markFor(Module m) {
        Works w = m.getClass().getAnnotation(Works.class);
        String where;
        if (w != null && w.value() == Works.Where.MiningMasters) where = pickaxe.get();
        else if (w != null && w.value() == Works.Where.DiamondFire) where = fire.get();
        else where = m.isCheat ? "" : allowed.get(); // not blocked by Asteroid's cheat filter: works on Mining Masters
        String mod = ModifiedCategory.isModified(m) ? modified.get().strip() : "";
        return (mod + " " + where.strip()).strip();
    }

    public static void apply() {
        Modules mods = Modules.get();
        if (mods == null || show == null) return;
        for (Module m : mods.getAll()) {
            String applied = APPLIED.get(m.name);
            // First time, or something else set the title since: that title is the clean one.
            if (applied == null || !applied.equals(m.title)) BASE.put(m.name, m.title);
            String base = BASE.get(m.name);
            String mark = show.get() ? markFor(m) : "";
            m.title = mark.isEmpty() ? base : mark + " " + base;
            APPLIED.put(m.name, m.title);
        }
    }
}
