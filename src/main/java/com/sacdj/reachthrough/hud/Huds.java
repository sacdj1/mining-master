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

    public static void register() {
        Hud hud = Hud.get();
        hud.register(LAYER_GUARD);
        hud.register(MINE_AREA);
        hud.register(FALL_PREVENTER);
        hud.register(LINE_GUARD);
        hud.register(ITEM_VALUE);
        hud.register(PROCESSOR);
        hud.register(PROGRESSION);
        hud.register(MUSEUM);
    }
}
