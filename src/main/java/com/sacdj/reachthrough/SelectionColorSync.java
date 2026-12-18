package com.sacdj.reachthrough;

import com.sacdj.reachthrough.modules.EntitySelection;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.render.BlockSelection;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;

/**
 * sync-colors (on both Block Selection and Entity Selection, one shared switch): their side and line colours are kept
 * the same. Change either module's colour and the other follows.
 */
public final class SelectionColorSync {
    private SelectionColorSync() {}

    private static final String DESC = "Keep Block Selection's and Entity Selection's side and line colours the same: change either and the other follows. (The same switch is on both modules.)";
    private static Setting<Boolean> blockSync, entitySync;
    private static boolean lastBlockSync, lastEntitySync, started;
    private static String lastBlock = "", lastEntity = "";

    /** The Entity Selection side of the switch (its module adds it to its own settings). */
    public static Setting<Boolean> entitySetting(meteordevelopment.meteorclient.settings.SettingGroup g) {
        entitySync = g.add(new BoolSetting.Builder().name("sync-colors").description(DESC).defaultValue(true).build());
        return entitySync;
    }

    public static void install() {
        BlockSelection bs = Modules.get().get(BlockSelection.class);
        if (bs == null) return;
        blockSync = bs.settings.getDefaultGroup().add(new BoolSetting.Builder().name("sync-colors").description(DESC).defaultValue(true).build());
    }

    @SuppressWarnings("unchecked")
    private static Setting<SettingColor> color(Module m, String name) {
        Setting<?> s = m.settings.get(name);
        return s != null && s.get() instanceof SettingColor ? (Setting<SettingColor>) s : null;
    }

    private static String key(Setting<SettingColor> side, Setting<SettingColor> line) {
        return side.get().getPacked() + "/" + side.get().rainbow + "|" + line.get().getPacked() + "/" + line.get().rainbow;
    }

    /** Every tick (ActivationWatchdog). */
    public static void tick() {
        Modules mods = Modules.get();
        if (mods == null || blockSync == null || entitySync == null) return;
        Module b = mods.get(BlockSelection.class), e = mods.get(EntitySelection.class);
        if (b == null || e == null) return;
        // the switch itself: one value on both modules
        if (!started) { lastBlockSync = blockSync.get(); lastEntitySync = entitySync.get(); }
        if (entitySync.get() != lastEntitySync && blockSync.get() != entitySync.get()) blockSync.set(entitySync.get());
        else if (blockSync.get() != lastBlockSync && entitySync.get() != blockSync.get()) entitySync.set(blockSync.get());
        lastBlockSync = blockSync.get();
        lastEntitySync = entitySync.get();

        Setting<SettingColor> bSide = color(b, "side-color"), bLine = color(b, "line-color");
        Setting<SettingColor> eSide = color(e, "side-color"), eLine = color(e, "line-color");
        if (bSide == null || bLine == null || eSide == null || eLine == null) return;
        String kb = key(bSide, bLine), ke = key(eSide, eLine);
        if (blockSync.get() && !kb.equals(ke)) {
            // the one that changed since last tick wins; at start, Block Selection's colours
            if (started && !ke.equals(lastEntity) && kb.equals(lastBlock)) {
                bSide.set(new SettingColor(eSide.get()));
                bLine.set(new SettingColor(eLine.get()));
            } else {
                eSide.set(new SettingColor(bSide.get()));
                eLine.set(new SettingColor(bLine.get()));
            }
            kb = key(bSide, bLine);
            ke = key(eSide, eLine);
        }
        lastBlock = kb;
        lastEntity = ke;
        started = true;
    }
}
