package com.sacdj.reachthrough.hud;

import com.sacdj.reachthrough.modules.FallPreventer;
import com.sacdj.reachthrough.modules.LayerGuard;
import com.sacdj.reachthrough.modules.MineArea;
import com.sacdj.reachthrough.modules.LineGuard;
import meteordevelopment.meteorclient.systems.hud.Hud;
import meteordevelopment.meteorclient.systems.hud.HudElementInfo;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;

import java.util.List;

/** Registers one status HUD element per module. Add them in the HUD editor (Mining Master group). */
public final class Huds {
    private Huds() {}

    static <T extends Module> T module(Class<T> c) {
        Modules m = Modules.get();
        return m == null ? null : m.get(c);
    }

    public static final HudElementInfo<StatusHud> LAYER_GUARD = new HudElementInfo<>(StatusHud.GROUP, "layer-guard-status",
        "Layer Guard: lowest breakable Y, BYPASS, OFF (looking down).", Huds::layerGuard);
    public static final HudElementInfo<StatusHud> MINE_AREA = new HudElementInfo<>(StatusHud.GROUP, "mine-area-status",
        "Mine Area: boxes, pending corner, whether you're inside.", Huds::mineArea);

    public static final HudElementInfo<StatusHud> LINE_GUARD = new HudElementInfo<>(StatusHud.GROUP, "line-guard-status",
        "Line Guard: the line's direction, locked/facing, BYPASS.", Huds::lineGuard);

    private static StatusHud lineGuard() {
        return new StatusHud(LINE_GUARD, () -> {
            LineGuard m = module(LineGuard.class);
            return m == null ? List.of() : m.hudLines();
        }, () -> { LineGuard m = module(LineGuard.class); return m != null && m.isActive(); }, "Line Guard: off");
    }

    public static final HudElementInfo<StatusHud> FALL_PREVENTER = new HudElementInfo<>(StatusHud.GROUP, "fall-preventer-status",
        "Fall Preventer: limit in use, the drop under you, and BLOCKED when it stops a break.", Huds::fallPreventer);

    private static StatusHud fallPreventer() {
        return new StatusHud(FALL_PREVENTER, () -> {
            FallPreventer m = module(FallPreventer.class);
            return m == null ? List.of() : m.hudLines();
        }, () -> { FallPreventer m = module(FallPreventer.class); return m != null && m.isActive(); }, "Fall Preventer: off");
    }

    private static StatusHud layerGuard() {
        return new StatusHud(LAYER_GUARD, () -> {
            LayerGuard m = module(LayerGuard.class);
            return m == null ? List.of() : m.hudLines();
        }, () -> { LayerGuard m = module(LayerGuard.class); return m != null && m.isActive(); }, "Layer Guard: off");
    }

    private static StatusHud mineArea() {
        return new StatusHud(MINE_AREA, () -> {
            MineArea m = module(MineArea.class);
            return m == null ? List.of() : m.hudLines();
        }, () -> { MineArea m = module(MineArea.class); return m != null && m.isActive(); }, "Mine Area: off");
    }

    public static final HudElementInfo<ValueHud> ITEM_VALUE = new HudElementInfo<>(StatusHud.GROUP, "item-value",
        "What your inventory, held stack and open menu are worth (DF item data). Choose whether the hotbar counts.", () -> new ValueHud(Huds.ITEM_VALUE));

    public static final HudElementInfo<ProcessorHud> PROCESSOR = new HudElementInfo<>(StatusHud.GROUP, "processor-jobs",
        "Your Processor jobs as last seen (also with the menu closed): item, progress bar, time left.", () -> new ProcessorHud(Huds.PROCESSOR));

    public static final HudElementInfo<ProgressionHud> PROGRESSION = new HudElementInfo<>(StatusHud.GROUP, "progression",
        "Guides you to your .goal item: next craft, recipe tree vs your inventory, materials still to find.", () -> new ProgressionHud(Huds.PROGRESSION));

    public static final HudElementInfo<MuseumHud> MUSEUM = new HudElementInfo<>(StatusHud.GROUP, "museum",
        "Museum progress: items and artifacts (from the Museum menu), Hermit Score, and the items you carry that it still lacks.", () -> new MuseumHud(Huds.MUSEUM));

    public static final HudElementInfo<CooldownHud> COOLDOWN = new HudElementInfo<>(StatusHud.GROUP, "item-cooldown",
        "Cooldown of the item you're holding (e.g. snowballs): icon, a bar that empties as it runs out, and the time left.", () -> new CooldownHud(Huds.COOLDOWN));

    public static final HudElementInfo<WarningsHud> WARNINGS = new HudElementInfo<>(StatusHud.GROUP, "warnings",
        "Module warnings and notices (can't mine that, guard messages, ...) instead of chat: each for a few seconds, repeats counted.", () -> new WarningsHud(Huds.WARNINGS));

    public static final HudElementInfo<AlertsHud> ALERTS = new HudElementInfo<>(StatusHud.GROUP, "alerts-text",
        "Alerts with HUD text on: the matched text in its own colours, for as long as its rule says.", () -> new AlertsHud(Huds.ALERTS));

    public static final HudElementInfo<StatusHud> SOUND_LISTENER = new HudElementInfo<>(StatusHud.GROUP, "sound-listener",
        "Sound Listener: every sound you hear right now (id, channel, pitch, distance, repeats).", Huds::soundListener);

    private static StatusHud soundListener() {
        return StatusHud.hiddenWhenOff(SOUND_LISTENER, () -> {
            com.sacdj.reachthrough.modules.SoundListener m = module(com.sacdj.reachthrough.modules.SoundListener.class);
            return m == null ? List.of() : m.hudLines();
        }, () -> { com.sacdj.reachthrough.modules.SoundListener m = module(com.sacdj.reachthrough.modules.SoundListener.class); return m != null && m.isActive(); }, "Sound Listener: off");
    }

    public static final HudElementInfo<StatusHud> BACKPACKS = new HudElementInfo<>(StatusHud.GROUP, "backpacks",
        "Backpacks: each backpack you carry, its slots and items (remembered when you open it).", Huds::backpacks);

    private static StatusHud backpacks() {
        return new StatusHud(BACKPACKS, com.sacdj.reachthrough.Backpacks::backpackLines,
            () -> { var g = com.sacdj.reachthrough.modules.GuiHelpers.s(); return g != null && g.readBackpacks.get(); }, "Backpacks: off");
    }


    public static void register() {
        Hud hud = Hud.get();
        hud.register(WARNINGS);
        hud.register(LAYER_GUARD);
        hud.register(MINE_AREA);
        hud.register(FALL_PREVENTER);
        hud.register(LINE_GUARD);
        hud.register(GuardsHud.INFO);
        hud.register(TabStatsHud.INFO);
        hud.register(NotesHud.INFO);
        hud.register(BlockDropsHud.INFO);
        hud.register(LookupHud.INFO);
        hud.register(PlotPerformanceHud.INFO);
        hud.register(ITEM_VALUE);
        hud.register(PROCESSOR);
        hud.register(PROGRESSION);
        hud.register(MUSEUM);
        hud.register(COOLDOWN);
        hud.register(ALERTS);
        hud.register(SOUND_LISTENER);
        hud.register(BACKPACKS);
        hud.register(AccessoryHud.INFO);
        hud.register(EngineerHud.INFO);
    }
}
