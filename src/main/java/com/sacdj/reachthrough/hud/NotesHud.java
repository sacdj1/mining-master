package com.sacdj.reachthrough.hud;

import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.ColorSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.StringListSetting;
import meteordevelopment.meteorclient.settings.StringSetting;
import meteordevelopment.meteorclient.systems.hud.Hud;
import meteordevelopment.meteorclient.systems.hud.HudElement;
import meteordevelopment.meteorclient.systems.hud.HudElementInfo;
import meteordevelopment.meteorclient.systems.hud.HudRenderer;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;

import java.util.ArrayList;
import java.util.List;

/**
 * Notes: your own lines on screen, e.g. "Magnesium = Basalt", "Mercury = Cinnabar". Edit them in its settings or
 * with .note (add / remove / clear). A line with "=" (or ":" / "->") shows its two sides in their own colours.
 */
public class NotesHud extends HudElement {
    public static final HudElementInfo<NotesHud> INFO = new HudElementInfo<>(StatusHud.GROUP, "notes",
        "Your own notes on screen (e.g. Magnesium = Basalt). Edit them here or with .note.", NotesHud::new);

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    public final Setting<List<String>> notes = sgGeneral.add(new StringListSetting.Builder()
        .name("notes")
        .description("One note per line. \"Magnesium = Basalt\" shows both sides in their own colours (key-color / value-color).")
        .defaultValue(new ArrayList<>())
        .build());

    private final Setting<String> title = sgGeneral.add(new StringSetting.Builder()
        .name("title")
        .description("A heading above the notes (empty = none).")
        .defaultValue("Notes")
        .build());

    private final Setting<Boolean> numbered = sgGeneral.add(new BoolSetting.Builder()
        .name("numbered")
        .description("Number the notes (the numbers .note remove takes).")
        .defaultValue(false)
        .build());

    private final Setting<Boolean> splitColors = sgGeneral.add(new BoolSetting.Builder()
        .name("split-colors")
        .description("A note with = (or : or ->) shows the part before it in key-color and the part after in value-color.")
        .defaultValue(true)
        .build());

    private final Setting<SettingColor> titleColor = sgGeneral.add(new ColorSetting.Builder()
        .name("title-color")
        .defaultValue(new SettingColor(255, 200, 60))
        .build());

    private final Setting<SettingColor> textColor = sgGeneral.add(new ColorSetting.Builder()
        .name("text-color")
        .description("Notes without a = (and the = itself).")
        .defaultValue(new SettingColor(220, 220, 220))
        .build());

    private final Setting<SettingColor> keyColor = sgGeneral.add(new ColorSetting.Builder()
        .name("key-color")
        .defaultValue(new SettingColor(120, 200, 255))
        .visible(splitColors::get)
        .build());

    private final Setting<SettingColor> valueColor = sgGeneral.add(new ColorSetting.Builder()
        .name("value-color")
        .defaultValue(new SettingColor(120, 255, 140))
        .visible(splitColors::get)
        .build());

    private final Setting<Boolean> hideWhenEmpty = sgGeneral.add(new BoolSetting.Builder()
        .name("hide-when-empty")
        .description("Show nothing when there are no notes (still shown in the HUD editor).")
        .defaultValue(true)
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

    public NotesHud() {
        super(INFO);
    }

    /** The first Notes element in the HUD, or null if none has been added. */
    public static NotesHud first() {
        for (HudElement e : Hud.get()) if (e instanceof NotesHud n) return n;
        return null;
    }

    @Override
    public void render(HudRenderer renderer) {
        List<String> list = notes.get();
        if (list.isEmpty() && hideWhenEmpty.get() && !isInEditor()) { setSize(0, 0); return; }
        Rows rows = new Rows();
        if (!title.get().isBlank()) rows.text(title.get(), titleColor.get());
        if (list.isEmpty()) rows.text("No notes (.note <text>)", textColor.get());
        for (int i = 0; i < list.size(); i++) {
            String n = list.get(i);
            String num = numbered.get() ? (i + 1) + ". " : "";
            int at = -1, len = 0;
            if (splitColors.get()) {
                for (String sep : new String[] {"->", "=", ":"}) {
                    int k = n.indexOf(sep);
                    if (k > 0 && (at < 0 || k < at)) { at = k; len = sep.length(); }
                }
            }
            if (at > 0) rows.segments(List.of(new Rows.Seg(num, textColor.get()), new Rows.Seg(n.substring(0, at), keyColor.get()),
                new Rows.Seg(n.substring(at, at + len), textColor.get()), new Rows.Seg(n.substring(at + len), valueColor.get())));
            else rows.text(num + n, textColor.get());
        }
        rows.draw(this, renderer, shadow.get(), scale.get(), alignment.get());
    }
}
