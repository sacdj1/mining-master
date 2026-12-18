package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.ReachThroughAddon;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;

/**
 * Dev: measures what the Goat Horn Player needs, on the server itself, and sets it: the instrument's real cooldown
 * (pairs of notes closer and closer together), how long a sound takes to come back, and how close a block may be
 * before a note stays silent (looking further and further down at the floor). Turns itself off when done; the report
 * is in mining-master/horn-calibration.txt.
 */
@Works(Works.Where.DiamondFire)
public class HornCalibrator extends Module {
    public HornCalibrator() {
        super(ReachThroughAddon.DEV_CATEGORY, "horn-calibrator", "Dev: measures the instrument's cooldown, sound delay and how far blocks must be, and sets the Goat Horn Player to match. Stand still on flat open ground with the horn in your hotbar.");
    }

    private HornPlayer player() { return Modules.get().get(HornPlayer.class); }

    @Override
    public void onActivate() {
        HornPlayer h = player();
        if (!h.isActive()) h.toggle();
        if (!h.startCalibration(() -> { if (isActive()) toggle(); })) toggle();
    }

    @Override
    public void onDeactivate() {
        HornPlayer h = player();
        if (h.calibrating()) h.stopCalibration();
    }
}
