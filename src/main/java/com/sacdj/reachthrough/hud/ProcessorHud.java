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
import net.minecraft.world.item.ItemStack;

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

    private final Setting<Boolean> outputs = sgGeneral.add(new BoolSetting.Builder()
        .name("outputs")
        .description("Under each job, what it turns into: each output's icon, how many and its odds. Needs the input item to have been seen once (with Item Info on).")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> outputCount = sgGeneral.add(new BoolSetting.Builder()
        .name("output-count")
        .description("How many items each job gives (\u2192N: 5 inputs = 1 output), for jobs started with this version.")
        .defaultValue(true)
        .build());

    private final Setting<Double> iconSize = sgGeneral.add(new DoubleSetting.Builder()
        .name("output-icon-size")
        .description("Size of the output icons, compared to normal item size (the HUD's scale applies on top).")
        .defaultValue(1)
        .range(0.5, 4)
        .sliderRange(0.5, 3)
        .visible(outputs::get)
        .build());

    private final Setting<Boolean> guaranteedMark = sgGeneral.add(new BoolSetting.Builder()
        .name("guaranteed-mark")
        .description("Mark outputs that always come out (100%, not a chance) with guaranteed-symbol. With outputs off, the job's line gets the mark when it has one.")
        .defaultValue(true)
        .build());

    private final Setting<String> guaranteedSymbol = sgGeneral.add(new meteordevelopment.meteorclient.settings.StringSetting.Builder()
        .name("guaranteed-symbol")
        .defaultValue("\u2605")
        .visible(guaranteedMark::get)
        .build());

    private final Setting<Boolean> hideWhenNone = sgGeneral.add(new BoolSetting.Builder()
        .name("hide-when-no-jobs")
        .description("Show nothing when no job is running (still shown in the HUD editor). Finished jobs waiting to be collected don't count unless finished-jobs-count is on.")
        .defaultValue(false)
        .build());

    private final Setting<Boolean> finishedCount = sgGeneral.add(new BoolSetting.Builder()
        .name("finished-jobs-count")
        .description("With hide-when-no-jobs: finished jobs (not collected yet) keep the HUD showing too.")
        .defaultValue(false)
        .visible(hideWhenNone::get)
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
        if (hideWhenNone.get() && !isInEditor() && !finishedCount.get() && jobs.stream().noneMatch(j -> j.left() > 0)) { setSize(0, 0); return; }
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
                : "Processor: " + running + " running · all done in " + (all.unsure() ? "~" : "") + ProcessorBars.fmt(all.left());
            int free = ProcessorBars.freeSlots();
            if (free > 0) t += " · " + free + " slot" + (free == 1 ? "" : "s") + " free";
            rows.text(t, running == 0 ? StatusHud.ON : StatusHud.INFO);
        }
        if (ProcessorBars.timesUnsure()) rows.text("Upgrades were reset: open the Processor to update the times", StatusHud.WARN);
        for (ProcessorBars.JobView j : jobs) {
            boolean done = j.left() <= 0;
            String mark = guaranteedMark.get() && !outputs.get() && guaranteed(j.name()) ? " " + guaranteedSymbol.get() : "";
            rows.text(j.name() + mark + (outputCount.get() && j.outputs() > 0 ? " \u2192" + j.outputs() : "") + "  " + (done ? "✔ done" : Math.round(j.progress() * 100) + "% · " + (j.unsure() ? "~" : "") + ProcessorBars.fmt(j.left())),
                done ? StatusHud.ON : StatusHud.INFO);
            if (bars.get()) rows.bar(j.progress(), color(j.progress()));
            if (outputs.get()) rows.icons(outputIcons(j.name(), guaranteedMark.get() ? guaranteedSymbol.get() : null), iconSize.get());
        }
        rows.draw(this, r, shadow.get(), scale.get(), alignment.get());
    }

    private static final Color CHANCE = new Color(255, 120, 255);

    /** The outputs of processing this item, as icons with "×N" / odds. */
    private static final Color SURE = new Color(255, 215, 70);

    /** Does processing this item always give something (an output with no chance roll)? */
    private static boolean guaranteed(String input) {
        ItemStack in = com.sacdj.reachthrough.ItemLooks.byName(input);
        if (in == null) return false;
        for (var o : com.sacdj.reachthrough.ItemLooks.outputs(in)) if (o.oneIn() <= 1) return true;
        return false;
    }

    private static List<Rows.Icon> outputIcons(String input, String sureMark) {
        List<Rows.Icon> out = new java.util.ArrayList<>();
        ItemStack in = com.sacdj.reachthrough.ItemLooks.byName(input);
        if (in == null) return out;
        boolean reveal = com.sacdj.reachthrough.modules.ItemInfo.revealHiddenOutputs();
        for (var o : com.sacdj.reachthrough.ItemLooks.outputs(in)) {
            boolean chance = o.oneIn() > 1;
            ItemStack look = chance && !reveal ? null : com.sacdj.reachthrough.ItemLooks.get(o.id());
            String text = (o.count() > 1 ? "×" + o.count() + " " : "") + (chance ? pct(100 / o.oneIn()) : "");
            boolean sure = !chance && sureMark != null && !sureMark.isBlank();
            if (sure) text = text.strip() + (text.isBlank() ? "" : " ") + sureMark;
            out.add(new Rows.Icon(look, text.isBlank() ? "" : text.strip(), chance ? CHANCE : sure ? SURE : StatusHud.INFO));
        }
        return out;
    }

    private static String pct(double p) {
        return (p >= 10 ? String.format(java.util.Locale.ROOT, "%.0f", p) : p >= 1 ? String.format(java.util.Locale.ROOT, "%.1f", p) : String.format(java.util.Locale.ROOT, "%.2f", p)) + "%";
    }

    /** Durability colours: red -> green as it fills. */
    private static Color color(double p) {
        int rgb = Mth.hsvToRgb((float) (p / 3.0), 1f, 1f);
        return new Color((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255, 255);
    }
}
