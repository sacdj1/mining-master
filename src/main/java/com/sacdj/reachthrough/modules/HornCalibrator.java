package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.ReachThroughAddon;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;

import java.util.Locale;

/**
 * Dev: measures what the Goat Horn Player needs, on the server itself, and sets it: the instrument's real cooldown
 * (pairs of notes closer and closer together, the close ones tried several times), how long a sound takes to come
 * back and how much that jitters, how far down notes still play, and how soon your real look may be sent back after
 * a note. Turns itself off when done; the report is in mining-master/horn-calibration.txt.
 */
@Works(Works.Where.DiamondFire)
public class HornCalibrator extends Module {
    private final SettingGroup sgTests = settings.getDefaultGroup();
    private final SettingGroup sgResults = settings.createGroup("Results");

    private final Setting<Boolean> cooldown = sgTests.add(new BoolSetting.Builder()
        .name("cooldown-test")
        .description("Pairs of notes closer and closer together: the shortest gap where the second note always plays is the cooldown.")
        .defaultValue(true)
        .build());

    private final Setting<Integer> repeats = sgTests.add(new IntSetting.Builder()
        .name("repeats")
        .description("How many times each close gap (270 to 210 ms) is tried. More = surer, and longer (about 12 s a round at 5 ms steps).")
        .defaultValue(3)
        .range(1, 10)
        .sliderRange(1, 6)
        .visible(cooldown::get)
        .build());

    private final Setting<Integer> fineStep = sgTests.add(new IntSetting.Builder()
        .name("fine-step-ms")
        .description("Steps between the close gaps tried (270, 265, 260... at 5).")
        .defaultValue(5)
        .range(1, 50)
        .sliderRange(5, 25)
        .visible(cooldown::get)
        .build());

    private final Setting<Boolean> down = sgTests.add(new BoolSetting.Builder()
        .name("looking-down-test")
        .description("Notes looking further and further down (10° to 44°), to find how low notes still play.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> lookBack = sgTests.add(new BoolSetting.Builder()
        .name("look-back-test")
        .description("Quick notes with your real look sent back after 0 to 3 ticks: finds how soon that may be without notes coming out at the wrong pitch.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> everyNote = sgTests.add(new BoolSetting.Builder()
        .name("every-note")
        .description("Also play each of the 25 notes (F#3 to F#5) once and check it plays, in tune. About 18 s more.")
        .defaultValue(false)
        .build());

    private final Setting<Boolean> apply = sgResults.add(new BoolSetting.Builder()
        .name("apply-results")
        .description("Set the Goat Horn Player to what was found. Off: only the report.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> margin = sgResults.add(new BoolSetting.Builder()
        .name("set-safety-margin")
        .description("Also set safety-margin-ms from how much the sound delay jitters (your lag).")
        .defaultValue(true)
        .build());

    public HornCalibrator() {
        super(ReachThroughAddon.DEV_CATEGORY, "horn-calibrator", "Dev: measures the instrument's cooldown, lag, how far down notes still play and how soon your look may go back, and sets the Goat Horn Player to match. Stand still with the horn in your hotbar.");
    }

    private HornPlayer player() { return Modules.get().get(HornPlayer.class); }

    @Override
    public void onActivate() {
        HornPlayer h = player();
        if (!h.isActive()) h.toggle();
        var o = new HornPlayer.CalibOptions(cooldown.get(), repeats.get(), fineStep.get(), down.get(), everyNote.get(), lookBack.get(), margin.get(), apply.get());
        if (!h.startCalibration(() -> { if (isActive()) toggle(); }, o)) toggle();
    }

    @Override
    public void onDeactivate() {
        HornPlayer h = player();
        if (h.calibrating()) h.stopCalibration();
    }

    @Override
    public String getInfoString() {
        HornPlayer h = player();
        return h.calibrating() ? String.format(Locale.ROOT, "%.0f%%", h.calibProgress() * 100) : null;
    }
}
