package com.sacdj.reachthrough.hud;

import com.sacdj.reachthrough.Notices;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.ColorSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.hud.HudElement;
import meteordevelopment.meteorclient.systems.hud.HudElementInfo;
import meteordevelopment.meteorclient.systems.hud.HudRenderer;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Module warnings and notices, instead of chat: each line for a few seconds, repeats counted (x3). */
public class WarningsHud extends HudElement implements Notices.WarningsHudSettings {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Double> seconds = sgGeneral.add(new DoubleSetting.Builder()
        .name("seconds")
        .description("How long each message stays.")
        .defaultValue(6).min(1).sliderRange(1, 30).build());

    private final Setting<Integer> maxLines = sgGeneral.add(new IntSetting.Builder()
        .name("max-lines")
        .description("Most messages shown at once; the oldest go first.")
        .defaultValue(4).min(1).sliderRange(1, 15).build());

    private final Setting<Double> scale = sgGeneral.add(new DoubleSetting.Builder()
        .name("scale").defaultValue(1).min(0.5).sliderRange(0.5, 3).build());

    private final Setting<Boolean> newestOnTop = sgGeneral.add(new BoolSetting.Builder()
        .name("newest-on-top").defaultValue(false).build());

    private final Setting<Boolean> moduleName = sgGeneral.add(new BoolSetting.Builder()
        .name("module-name").description("Start each line with the module's name.").defaultValue(true).build());

    private final Setting<Boolean> centered = sgGeneral.add(new BoolSetting.Builder()
        .name("centered").description("Centre each line in the element.").defaultValue(true).build());

    private final Setting<Boolean> alsoChat = sgGeneral.add(new BoolSetting.Builder()
        .name("also-in-chat").description("Also send them to chat / the action bar like before.").defaultValue(false).build());

    private final Setting<Boolean> fade = sgGeneral.add(new BoolSetting.Builder()
        .name("fade-out").description("Fade each line out over its last half second.").defaultValue(true).build());

    private final Setting<Boolean> shadow = sgGeneral.add(new BoolSetting.Builder()
        .name("shadow").defaultValue(true).build());

    private final Setting<SettingColor> warnColor = sgGeneral.add(new ColorSetting.Builder()
        .name("warning-color").defaultValue(new SettingColor(255, 190, 60)).build());

    private final Setting<SettingColor> infoColor = sgGeneral.add(new ColorSetting.Builder()
        .name("info-color").defaultValue(new SettingColor(230, 230, 230)).build());

    private final Setting<SettingColor> nameColor = sgGeneral.add(new ColorSetting.Builder()
        .name("module-name-color").defaultValue(new SettingColor(150, 150, 150)).build());

    public WarningsHud(HudElementInfo<?> info) { super(info); }

    @Override
    public boolean alsoInChat() { return alsoChat.get(); }

    @Override
    public void render(HudRenderer r) {
        long life = (long) (seconds.get() * 1000);
        List<Notices.Entry> all = Notices.entries(life);
        List<Notices.Entry> shown = new ArrayList<>(all.subList(Math.max(0, all.size() - maxLines.get()), all.size()));
        if (newestOnTop.get()) Collections.reverse(shown);
        boolean preview = shown.isEmpty() && isInEditor();
        if (shown.isEmpty() && !preview) { setSize(0, 0); return; }
        double s = scale.get();
        double lh = r.textHeight(shadow.get(), s) + 2 * s;
        long now = System.currentTimeMillis();
        List<String[]> lines = new ArrayList<>(); // name, text
        List<Integer> alphas = new ArrayList<>();
        List<Notices.Kind> kinds = new ArrayList<>();
        if (preview) { lines.add(new String[]{"Warnings: ", "module warnings show here"}); alphas.add(255); kinds.add(Notices.Kind.Warning); }
        for (Notices.Entry e : shown) {
            long left = e.at + life - now;
            alphas.add(fade.get() && left < 500 ? (int) Math.max(20, 255 * left / 500.0) : 255);
            String text = e.text + (e.count > 1 ? "  x" + e.count : "");
            lines.add(new String[]{moduleName.get() && !e.module.isEmpty() ? e.module + ": " : "", text});
            kinds.add(e.kind);
        }
        double maxW = 0;
        for (String[] l : lines) maxW = Math.max(maxW, r.textWidth(l[0], shadow.get(), s) + r.textWidth(l[1], shadow.get(), s));
        for (int i = 0; i < lines.size(); i++) {
            String[] l = lines.get(i);
            int a = alphas.get(i);
            double w = r.textWidth(l[0], shadow.get(), s) + r.textWidth(l[1], shadow.get(), s);
            double cx = x + (centered.get() ? (maxW - w) / 2 : 0), cy = y + i * lh;
            if (!l[0].isEmpty()) {
                cx = r.text(l[0], cx, cy, withAlpha(nameColor.get(), a), shadow.get(), s);
            }
            r.text(l[1], cx, cy, withAlpha(kinds.get(i) == Notices.Kind.Warning ? warnColor.get() : infoColor.get(), a), shadow.get(), s);
        }
        setSize(maxW, lines.size() * lh);
    }

    private static Color withAlpha(Color c, int a) {
        return new Color(c.r, c.g, c.b, c.a * a / 255);
    }
}
