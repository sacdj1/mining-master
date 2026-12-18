package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.ReachThroughAddon;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;

/**
 * Dev: measures what the Goat Horn Player needs, on the server itself, and sets it: the instrument's real cooldown
 * (pairs of notes closer and closer together), how long a sound takes to come back, and how far down notes still
 * play (looking further and further down). Turns itself off when done; the report
 * is in mining-master/horn-calibration.txt.
 */
@Works(Works.Where.DiamondFire)
public class HornCalibrator extends Module {
    private final Setting<Boolean> everyNote = settings.getDefaultGroup().add(new BoolSetting.Builder()
        .name("every-note")
        .description("Also play each of the 25 notes (F#3 to F#5) once and check it plays, in tune. About 18 s more.")
        .defaultValue(false)
        .build());

    public HornCalibrator() {
        super(ReachThroughAddon.DEV_CATEGORY, "horn-calibrator", "Dev: measures the instrument's cooldown, sound delay and how far down notes still play, and sets the Goat Horn Player to match. Stand still with the horn in your hotbar.");
    }

    private HornPlayer player() { return Modules.get().get(HornPlayer.class); }

    @Override
    public void onActivate() {
        HornPlayer h = player();
        if (!h.isActive()) h.toggle();
        if (!h.startCalibration(() -> { if (isActive()) toggle(); }, everyNote.get())) toggle();
    }

    @Override
    public void onDeactivate() {
        HornPlayer h = player();
        if (h.calibrating()) h.stopCalibration();
    }
}
