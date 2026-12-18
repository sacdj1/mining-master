package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.ReachThroughAddon;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.StringSetting;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Marks module titles with where they work (like VL+'s origin marks): a pickaxe for the ones that only do something on
 * Mining Masters, a fire for the ones that only work on DiamondFire. Turning this module off takes the marks away.
 * Titles are changed in place (Module.title isn't final in Asteroid) and put back exactly as they were.
 */
@Works(Works.Where.Anywhere)
public class ModuleMarks extends Module {
    // Where each module works comes from its @Works annotation (every module has one; the build checks it).

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<String> pickaxe = sgGeneral.add(new StringSetting.Builder()
        .name("mining-masters-mark")
        .description("Put before modules that only work on Mining Masters.")
        .defaultValue("⛏")
        .onChanged(v -> refresh())
        .build());

    private final Setting<String> fire = sgGeneral.add(new StringSetting.Builder()
        .name("diamondfire-mark")
        .description("Put before modules that only work on DiamondFire (any plot).")
        .defaultValue("🔥")
        .onChanged(v -> refresh())
        .build());

    /** Module name -> its title before any mark. */
    private static final Map<String, String> base = new HashMap<>();

    public ModuleMarks() {
        super(ReachThroughAddon.CATEGORY, "module-marks", "Marks modules with where they work: ⛏ only on Mining Masters, 🔥 only on DiamondFire. Turn off to hide the marks.");
    }

    @Override
    public void onActivate() {
        refresh();
    }

    @Override
    public void onDeactivate() {
        restore();
    }

    private String markFor(Module m) {
        Works w = m.getClass().getAnnotation(Works.class);
        if (w == null) return "";
        return switch (w.value()) {
            case MiningMasters -> pickaxe.get();
            case DiamondFire -> fire.get();
            case Anywhere -> "";
        };
    }

    private void refresh() {
        Modules mods = Modules.get();
        if (mods == null) return;
        if (!isActive()) { restore(); return; }
        for (Module m : mods.getAll()) {
            String mark = markFor(m).strip();
            String b = base.computeIfAbsent(m.name, k -> m.title);
            m.title = mark.isEmpty() ? b : mark + " " + b;
        }
    }

    private static void restore() {
        Modules mods = Modules.get();
        if (mods == null) return;
        for (Module m : mods.getAll()) {
            String b = base.get(m.name);
            if (b != null) m.title = b;
        }
    }
}
