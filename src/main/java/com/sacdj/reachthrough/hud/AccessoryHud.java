package com.sacdj.reachthrough.hud;

import com.sacdj.reachthrough.Backpacks;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.ColorSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.hud.HudElement;
import meteordevelopment.meteorclient.systems.hud.HudElementInfo;
import meteordevelopment.meteorclient.systems.hud.HudRenderer;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import net.minecraft.network.chat.Style;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Accessory Bag HUD: the accessories in your bag (remembered when you open it), each in its own name colour, with
 * its points (♦) and, optionally, what it does, with the numbers in it highlighted.
 */
public class AccessoryHud extends HudElement {
    public static final HudElementInfo<AccessoryHud> INFO = new HudElementInfo<>(StatusHud.GROUP, "accessory-bag",
        "Accessory Bag: your accessories, their points and effects (remembered when you open the bag).", AccessoryHud::new);

    /** Numbers worth noticing in an effect: +5%, 2x, 1.5, 10♦, ... */
    private static final Pattern NUMBER = Pattern.compile("[+\\-]?\\d+(?:[.,]\\d+)?\\s*(?:%|x\\b|\\u2666)?|\\bx\\d+(?:\\.\\d+)?");

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgColours = settings.createGroup("Colours");

    private final Setting<Boolean> hideWhenOff = sgGeneral.add(new BoolSetting.Builder()
        .name("hide-when-off").description("Show nothing while reading backpacks is off (GUI Helpers).").defaultValue(false).build());
    private final Setting<Boolean> showEffects = sgGeneral.add(new BoolSetting.Builder()
        .name("show-effects").description("Show what each accessory does (its lore). Off = just names and points.").defaultValue(true).build());
    private final Setting<Boolean> fullEffects = sgGeneral.add(new BoolSetting.Builder()
        .name("full-effects").description("The whole effect text, not just its first sentence.").defaultValue(false).visible(showEffects::get).build());
    private final Setting<Boolean> effectOwnLine = sgGeneral.add(new BoolSetting.Builder()
        .name("effect-on-own-line").description("Put the effect on a line under the name instead of after it.").defaultValue(false).visible(showEffects::get).build());
    private final Setting<Boolean> showPoints = sgGeneral.add(new BoolSetting.Builder()
        .name("show-points").description("Each accessory's points (♦).").defaultValue(true).build());
    private final Setting<Boolean> shadow = sgGeneral.add(new BoolSetting.Builder().name("shadow").defaultValue(true).build());
    private final Setting<Double> scale = sgGeneral.add(new DoubleSetting.Builder().name("scale").defaultValue(1).range(0.5, 3).sliderRange(0.5, 2).build());
    private final Setting<meteordevelopment.meteorclient.systems.hud.Alignment> alignment = Rows.alignmentSetting(sgGeneral);

    private final Setting<Boolean> nameColours = sgColours.add(new BoolSetting.Builder()
        .name("item-name-colours").description("Each accessory's name in its own (rarity) colour.").defaultValue(true).build());
    private final Setting<SettingColor> titleColor = colour("title-color", "The \"Accessory Bag\" title.", 255, 200, 80);
    private final Setting<SettingColor> nameColor = colour("name-color", "Accessory names (when item-name-colours is off, or a name has no colour).", 235, 235, 235);
    private final Setting<SettingColor> pointsColor = colour("points-color", "Points (♦).", 85, 255, 255);
    private final Setting<SettingColor> effectColor = colour("effect-color", "Effect text.", 170, 170, 170);
    private final Setting<SettingColor> numberColor = colour("number-color", "Numbers inside the effect text (+5%, 2x...).", 110, 235, 110);
    private final Setting<SettingColor> dimColor = colour("dim-color", "Separators and \"how long ago\".", 120, 120, 120);

    private Setting<SettingColor> colour(String name, String desc, int r, int g, int b) {
        return sgColours.add(new ColorSetting.Builder().name(name).description(desc).defaultValue(new SettingColor(r, g, b)).build());
    }

    public AccessoryHud() {
        super(INFO);
    }

    @Override
    public void render(HudRenderer r) {
        var gh = com.sacdj.reachthrough.modules.GuiHelpers.s();
        boolean on = gh != null && gh.readBackpacks.get();
        Rows rows = new Rows();
        if (!on) {
            if (hideWhenOff.get() && !isInEditor()) { setSize(0, 0); return; }
            rows.text("Accessory Bag: read-backpacks is off (GUI Helpers)", StatusHud.OFF);
        } else {
            List<ItemStack> items = Backpacks.accessoryItems();
            if (items == null) rows.text("Accessory Bag: open it once to read it", StatusHud.WARN);
            else {
                int pts = 0;
                for (ItemStack st : items) pts += Backpacks.points(st);
                List<Rows.Seg> head = new ArrayList<>();
                head.add(new Rows.Seg("Accessory Bag  ", titleColor.get()));
                head.add(new Rows.Seg(items.size() + (items.size() == 1 ? " item" : " items"), nameColor.get()));
                head.add(new Rows.Seg(" · ", dimColor.get()));
                head.add(new Rows.Seg(pts + "♦", pointsColor.get()));
                head.add(new Rows.Seg(" · " + Backpacks.agoText(Backpacks.accessorySeen()), dimColor.get()));
                rows.segments(head);
                if (items.isEmpty()) rows.text("  (empty)", StatusHud.OFF);
                for (ItemStack st : items) {
                    List<Rows.Seg> line = new ArrayList<>();
                    line.add(new Rows.Seg("  " + st.getHoverName().getString(), nameColor(st)));
                    int p = Backpacks.points(st);
                    if (showPoints.get() && p > 0) line.add(new Rows.Seg(" " + p + "♦", pointsColor.get()));
                    String e = showEffects.get() ? Backpacks.effect(st, fullEffects.get()) : "";
                    if (!e.isEmpty() && effectOwnLine.get()) {
                        rows.segments(line);
                        line = new ArrayList<>();
                        line.add(new Rows.Seg("    ", effectColor.get()));
                        highlight(line, e);
                    } else if (!e.isEmpty()) {
                        line.add(new Rows.Seg(": ", dimColor.get()));
                        highlight(line, e);
                    }
                    rows.segments(line);
                }
            }
        }
        rows.draw(this, r, shadow.get(), scale.get(), alignment.get());
    }

    /** The effect text, with its numbers in number-color. */
    private void highlight(List<Rows.Seg> out, String text) {
        Matcher m = NUMBER.matcher(text);
        int last = 0;
        while (m.find()) {
            if (m.start() > last) out.add(new Rows.Seg(text.substring(last, m.start()), effectColor.get()));
            out.add(new Rows.Seg(m.group(), numberColor.get()));
            last = m.end();
        }
        if (last < text.length()) out.add(new Rows.Seg(text.substring(last), effectColor.get()));
    }

    private Color nameColor(ItemStack st) {
        if (!nameColours.get()) return nameColor.get();
        Integer[] c = {null};
        st.getHoverName().visit((Style style, String part) -> {
            if (!part.isBlank() && style.getColor() != null) { c[0] = style.getColor().getValue(); return Optional.of(Boolean.TRUE); }
            return Optional.empty();
        }, Style.EMPTY);
        if (c[0] == null) return nameColor.get();
        return new Color((c[0] >> 16) & 255, (c[0] >> 8) & 255, c[0] & 255);
    }
}
