package com.sacdj.reachthrough.hud;

import com.sacdj.reachthrough.modules.ProcessorBars;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.hud.HudElement;
import meteordevelopment.meteorclient.systems.hud.HudElementInfo;
import meteordevelopment.meteorclient.systems.hud.HudRenderer;
import meteordevelopment.meteorclient.utils.render.color.Color;
import net.minecraft.util.Mth;

import java.util.List;

/** The Processor jobs as last seen (also with the menu closed): each job's item, a progress bar and time left. */
public class ProcessorHud extends HudElement {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Boolean> bars = sgGeneral.add(new BoolSetting.Builder()
        .name("bars")
        .description("A progress bar under each job.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> total = sgGeneral.add(new BoolSetting.Builder()
        .name("all-jobs-line")
        .description("A first line with how many jobs run and when all of them are done.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> hideWhenNone = sgGeneral.add(new BoolSetting.Builder()
        .name("hide-when-no-jobs")
        .description("Show nothing when there are no jobs (still shown in the HUD editor).")
        .defaultValue(false)
        .build());

    private final Setting<Boolean> shadow = sgGeneral.add(new BoolSetting.Builder()
        .name("shadow")
        .defaultValue(true)
        .build());

    private final Setting<Double> scale = sgGeneral.add(new DoubleSetting.Builder()
        .name("scale")
        .defaultValue(1)
        .range(0.5, 3)
        .sliderRange(0.5, 2)
        .build());

    private final Setting<meteordevelopment.meteorclient.systems.hud.Alignment> alignment = Rows.alignmentSetting(sgGeneral);

    public ProcessorHud(HudElementInfo<?> info) {
        super(info);
    }

    @Override
    public void render(HudRenderer r) {
        Rows rows = new Rows();
        if (!ProcessorBars.enabled()) {
            rows.text("Processor: off (Item Info)", StatusHud.OFF);
            rows.draw(this, r, shadow.get(), scale.get(), alignment.get());
            return;
        }
        List<ProcessorBars.JobView> jobs = ProcessorBars.lastSeen();
        if (jobs.isEmpty()) {
            if (hideWhenNone.get() && !isInEditor()) { setSize(0, 0); return; }
            rows.text("Processor: no jobs", StatusHud.OFF);
            rows.draw(this, r, shadow.get(), scale.get(), alignment.get());
            return;
        }
        if (total.get()) {
            ProcessorBars.JobView all = ProcessorBars.allJobs();
            long running = jobs.stream().filter(j -> j.left() > 0).count();
            String t = all == null || all.left() <= 0 ? "Processor: " + jobs.size() + " job" + (jobs.size() == 1 ? "" : "s") + " ✔ all done"
                : "Processor: " + running + " running · all done in " + ProcessorBars.fmt(all.left());
            rows.text(t, running == 0 ? StatusHud.ON : StatusHud.INFO);
        }
        for (ProcessorBars.JobView j : jobs) {
            boolean done = j.left() <= 0;
            rows.text(j.name() + "  " + (done ? "✔ done" : Math.round(j.progress() * 100) + "% · " + ProcessorBars.fmt(j.left())),
                done ? StatusHud.ON : StatusHud.INFO);
            if (bars.get()) rows.bar(j.progress(), color(j.progress()));
        }
        rows.draw(this, r, shadow.get(), scale.get(), alignment.get());
    }

    /** Durability colours: red -> green as it fills. */
    private static Color color(double p) {
        int rgb = Mth.hsvToRgb((float) (p / 3.0), 1f, 1f);
        return new Color((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255, 255);
    }
}
