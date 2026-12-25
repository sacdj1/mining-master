package com.sacdj.reachthrough;

import com.sacdj.reachthrough.modules.PlotSwitch;
import com.sacdj.reachthrough.modules.Works;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The only-on-plot switch every Mining Master module gets. With it on, the module only runs on the Mining Masters
 * plot: it turns itself off when you leave (or when you switch it on somewhere else) and back on when you get there.
 * A module waiting like that still saves as on. Switching a waiting module on again cancels the wait.
 */
public final class OnlyOnPlot {
    private static final Map<Module, Setting<Boolean>> SWITCH = new IdentityHashMap<>();
    /** Modules that are off only because you're not on the plot: they turn back on there. */
    private static final Set<Module> WAITING = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
    private static boolean resuming;
    private static long heldAt;

    private OnlyOnPlot() {}

    /** Adds the switch to every module of this addon. Call after the modules are added (before the config loads). */
    private static Setting<Boolean> errorSound, hidePlotHud;

    /** HUD elements that only mean something on the Mining Masters plot. */
    private static final Set<String> PLOT_HUD = Set.of("item-value", "processor-jobs", "progression", "museum", "tab-stats",
        "plot-performance", "accessory-bag", "engineer", "block-drops", "mine-area-status", "backpacks");

    /** hide-plot-hud-off-plot: a plot-only HUD element while you're known to be off the plot (the HUD editor still shows it). */
    public static boolean hudHidden(meteordevelopment.meteorclient.systems.hud.HudElement e) {
        if (hidePlotHud == null || !hidePlotHud.get() || !PLOT_HUD.contains(e.info.name)) return false;
        if (Minecraft.getInstance().level == null || ServerInfo.plotPending()) return false;
        return !ServerInfo.onPlot();
    }

    public static void install() {
        if (errorSound == null) {
            var g = meteordevelopment.meteorclient.systems.config.Config.get().settings.createGroup("Mining Master: Plot-Only Modules");
            errorSound = g.add(new BoolSetting.Builder()
                .name("plot-only-error-sound")
                .description("A short error sound when you try to turn on a module that only works on the Mining Masters plot while you're somewhere else.")
                .defaultValue(true)
                .build());
            hidePlotHud = g.add(new BoolSetting.Builder()
                .name("hide-plot-hud-off-plot")
                .description("Hide the HUD elements that only matter on the Mining Masters plot (item value, processor, progression, museum, tab list stats, plot performance, accessory bag, engineer, block drops, mine area, backpacks) everywhere else: other DF plots, other servers, singleplayer. The HUD editor still shows them.")
                .defaultValue(true)
                .build());
        }
        for (Module m : Modules.get().getAll()) {
            if (!m.getClass().getName().startsWith("com.sacdj.reachthrough.") || SWITCH.containsKey(m)) continue;
            PlotSwitch ps = m.getClass().getAnnotation(PlotSwitch.class);
            Works w = m.getClass().getAnnotation(Works.class);
            PlotSwitch.Mode mode = ps != null ? ps.value() : w != null && w.value() == Works.Where.MiningMasters ? PlotSwitch.Mode.On : PlotSwitch.Mode.Off;
            if (mode == PlotSwitch.Mode.None) continue;
            SWITCH.put(m, m.settings.getDefaultGroup().add(new BoolSetting.Builder()
                .name("only-on-plot")
                .description("Only works on the Mining Masters plot: turns off when you leave and back on when you return.")
                .defaultValue(mode == PlotSwitch.Mode.On)
                .build()));
        }
    }

    private static boolean restricted(Module m) {
        Setting<Boolean> s = SWITCH.get(m);
        return s != null && s.get();
    }

    /** From Module.activate: true = don't switch it on now (it waits for the plot instead, or the wait is cancelled). */
    public static boolean holdBack(Module m) {
        if (resuming || !restricted(m) || ServerInfo.onPlot()) return false;
        boolean inGame = Minecraft.getInstance().level != null;
        heldAt = System.currentTimeMillis();
        if (inGame && errorSound != null && errorSound.get())
            Minecraft.getInstance().getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                net.minecraft.sounds.SoundEvents.NOTE_BLOCK_BASS.value(), 0.6f, 0.7f));
        if (WAITING.remove(m)) {
            if (inGame) Notices.info(m, "Cancelled: won't turn on when you get to the plot.");
        } else {
            WAITING.add(m);
            if (inGame) Notices.info(m, "Only works on the Mining Masters plot: turns on when you get there (or turn off its only-on-plot setting).");
        }
        return true;
    }

    /** From Module.sendToggledMsg: no "toggled off" right after a module was held back (its key bind). */
    public static boolean quiet() {
        return System.currentTimeMillis() - heldAt < 250;
    }

    /** From Module.toTag: a waiting module saves as on. */
    public static void save(Module m, CompoundTag tag) {
        if (tag != null && WAITING.contains(m) && tag.contains("active")) tag.putBoolean("active", true);
    }

    public static boolean waiting(Module m) {
        return WAITING.contains(m);
    }

    /** Every tick: pause the plot-only modules off the plot, turn the waiting ones back on at the plot. */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || SWITCH.isEmpty()) return;
        boolean onPlot = ServerInfo.onPlot();
        if (!onPlot && ServerInfo.plotPending()) return; // the /locate check hasn't answered yet: change nothing
        if (!onPlot) {
            List<String> paused = new ArrayList<>();
            for (Map.Entry<Module, Setting<Boolean>> e : SWITCH.entrySet()) {
                Module m = e.getKey();
                if (!e.getValue().get() || !m.isActive()) continue;
                m.toggle();
                if (!m.isActive()) {
                    WAITING.add(m);
                    paused.add(m.title);
                }
            }
            if (!paused.isEmpty()) ChatUtils.infoPrefix("Mining Master", "Off the plot, so paused until you're back: %s.", String.join(", ", paused));
        }
        if (WAITING.isEmpty()) return;
        List<String> back = new ArrayList<>();
        for (Module m : new LinkedHashSet<>(WAITING)) {
            if (onPlot || !restricted(m)) {
                WAITING.remove(m);
                if (!m.isActive()) {
                    resuming = true;
                    try {
                        m.toggle();
                    } finally {
                        resuming = false;
                    }
                }
                if (m.isActive() && onPlot) back.add(m.title);
            }
        }
        if (!back.isEmpty()) ChatUtils.infoPrefix("Mining Master", "On the plot: turned back on %s.", String.join(", ", back));
    }
}
