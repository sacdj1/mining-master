package com.sacdj.reachthrough.hud;

import com.sacdj.reachthrough.Progression;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.hud.HudElement;
import meteordevelopment.meteorclient.systems.hud.HudElementInfo;
import meteordevelopment.meteorclient.systems.hud.HudRenderer;

import java.util.List;

/** Guides you to the item picked with .goal: the next craft, the recipe tree against your inventory, what to find. */
public class ProgressionHud extends HudElement {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Boolean> tree = sgGeneral.add(new BoolSetting.Builder()
        .name("recipe-tree")
        .description("Every ingredient with have/need: ✔ have, ⚒ can craft now, ◇ craft once you have more, ✘ still to find.")
        .defaultValue(true)
        .build());

    private final Setting<Integer> depth = sgGeneral.add(new IntSetting.Builder()
        .name("tree-depth")
        .description("How many levels of the tree to show (sub-recipes of sub-recipes...).")
        .defaultValue(3)
        .range(1, 10)
        .sliderRange(1, 6)
        .visible(tree::get)
        .build());

    private final Setting<Boolean> find = sgGeneral.add(new BoolSetting.Builder()
        .name("still-need-line")
        .description("One line with every material (no recipe) you still have to find, with amounts.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> hideWhenNone = sgGeneral.add(new BoolSetting.Builder()
        .name("hide-without-goal")
        .description("Show nothing when no goal is set (still shown in the HUD editor).")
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

    /** Worked out at most every 250 ms (it walks the whole recipe tree). */
    private List<StatusHud.Line> cached = List.of();
    private long cachedAt;

    public ProgressionHud(HudElementInfo<?> info) {
        super(info);
    }

    @Override
    public void render(HudRenderer r) {
        if (Progression.goal() == null && hideWhenNone.get() && !isInEditor()) {
            setSize(0, 0);
            return;
        }
        long now = System.currentTimeMillis();
        if (now - cachedAt > 250) {
            cachedAt = now;
            cached = Progression.lines(tree.get(), depth.get(), find.get());
        }
        Rows rows = new Rows();
        for (StatusHud.Line line : cached) rows.text(line.text(), line.color());
        rows.draw(this, r, shadow.get(), scale.get(), alignment.get());
    }
}
