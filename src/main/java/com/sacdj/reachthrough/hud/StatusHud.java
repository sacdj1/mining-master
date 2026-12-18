package com.sacdj.reachthrough.hud;

import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.hud.HudElement;
import meteordevelopment.meteorclient.systems.hud.HudElementInfo;
import meteordevelopment.meteorclient.systems.hud.HudGroup;
import meteordevelopment.meteorclient.systems.hud.HudRenderer;
import meteordevelopment.meteorclient.utils.render.color.Color;

import java.util.List;
import java.util.function.Supplier;

/** A small text HUD element showing a module's live status, one coloured line per fact. */
public class StatusHud extends HudElement {
    public static final HudGroup GROUP = new HudGroup("Mining Master");

    public record Line(String text, Color color) {}

    public static final Color ON = new Color(110, 230, 110);
    public static final Color OFF = new Color(150, 150, 150);
    public static final Color WARN = new Color(255, 215, 70);
    public static final Color ALERT = new Color(255, 140, 50);
    public static final Color BAD = new Color(255, 80, 80);
    public static final Color INFO = new Color(220, 220, 220);

    /** hide-when-off's default for the element being built (see hiddenWhenOff). Read by the field initialiser below. */
    private static boolean hideDefault;

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Boolean> hideWhenOff = sgGeneral.add(new BoolSetting.Builder()
        .name("hide-when-off")
        .description("Show nothing while the module is turned off.")
        .defaultValue(hideDefault)
        .build()
    );

    private final Setting<Boolean> shadow = sgGeneral.add(new BoolSetting.Builder()
        .name("shadow")
        .defaultValue(true)
        .build()
    );

    private final Setting<Double> scale = sgGeneral.add(new DoubleSetting.Builder()
        .name("scale")
        .defaultValue(1)
        .range(0.5, 3)
        .sliderRange(0.5, 2)
        .build()
    );

    private final Setting<meteordevelopment.meteorclient.systems.hud.Alignment> alignment = Rows.alignmentSetting(sgGeneral);

    private final Supplier<List<Line>> lines;
    private final Supplier<Boolean> moduleOn;
    private final String placeholder;

    /** False = draw nothing at all, even in the HUD editor (e.g. a locked module). */
    private Supplier<Boolean> available = () -> true;

    public StatusHud(HudElementInfo<?> info, Supplier<List<Line>> lines, Supplier<Boolean> moduleOn, String placeholder, Supplier<Boolean> available) {
        this(info, lines, moduleOn, placeholder);
        this.available = available;
    }

    public StatusHud(HudElementInfo<?> info, Supplier<List<Line>> lines, Supplier<Boolean> moduleOn, String placeholder) {
        super(info);
        this.lines = lines;
        this.moduleOn = moduleOn;
        this.placeholder = placeholder;
    }

    /** Like the constructor, but hide-when-off starts on (the element shows nothing while its module is off). */
    public static StatusHud hiddenWhenOff(HudElementInfo<?> info, Supplier<List<Line>> lines, Supplier<Boolean> moduleOn, String placeholder) {
        hideDefault = true;
        try {
            return new StatusHud(info, lines, moduleOn, placeholder);
        } finally {
            hideDefault = false;
        }
    }

    @Override
    public void render(HudRenderer renderer) {
        if (!available.get()) {
            setSize(0, 0);
            return;
        }
        List<Line> list;
        if (hideWhenOff.get() && !moduleOn.get()) {
            if (!isInEditor()) {
                setSize(0, 0);
                return;
            }
            list = List.of(new Line(placeholder, OFF));
        } else {
            list = lines.get();
        }

        Rows rows = new Rows();
        for (Line line : list) rows.text(line.text(), line.color());
        rows.draw(this, renderer, shadow.get(), scale.get(), alignment.get());
    }
}
