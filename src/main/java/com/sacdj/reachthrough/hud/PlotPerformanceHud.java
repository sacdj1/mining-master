package com.sacdj.reachthrough.hud;

import com.sacdj.reachthrough.ServerInfo;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.ColorSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.StringListSetting;
import meteordevelopment.meteorclient.systems.hud.HudElement;
import meteordevelopment.meteorclient.systems.hud.HudElementInfo;
import meteordevelopment.meteorclient.systems.hud.HudRenderer;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Plot Performance: the plot's own numbers from the tab list ("TPS: 20  CPU: 5.8%  Players: 2"), so you can see
 * when the plot is lagging. TPS and CPU are coloured by how healthy they are.
 */
public class PlotPerformanceHud extends HudElement {
    public static final HudElementInfo<PlotPerformanceHud> INFO = new HudElementInfo<>(StatusHud.GROUP, "plot-performance",
        "The plot's TPS, CPU and player count from the tab list.", PlotPerformanceHud::new);

    public enum Layout { OneLine, Lines }
    public enum ColorBy { Health, Tablist, Plain }

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgLimits = settings.createGroup("Colours");

    private final Setting<List<String>> fields = sgGeneral.add(new StringListSetting.Builder()
        .name("fields")
        .description("What to show, by its name in the tab list (any case): each is read as its name, then its number.")
        .defaultValue(List.of("TPS", "CPU", "Players"))
        .onChanged(v -> patterns = null)
        .build());

    private final Setting<Layout> layout = sgGeneral.add(new EnumSetting.Builder<Layout>()
        .name("layout")
        .description("OneLine = TPS 20 · CPU 5.8% · Players 2. Lines = one per line.")
        .defaultValue(Layout.OneLine)
        .build());

    private final Setting<Boolean> title = sgGeneral.add(new BoolSetting.Builder()
        .name("title")
        .description("A \"Plot\" heading in front (above with Lines).")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> hideOff = sgGeneral.add(new BoolSetting.Builder()
        .name("hide-off-plot")
        .description("Show nothing when the tab list has none of the fields (not on a plot that shows them; still shown in the HUD editor).")
        .defaultValue(true)
        .build());

    private final Setting<ColorBy> colorBy = sgLimits.add(new EnumSetting.Builder<ColorBy>()
        .name("color-by")
        .description("Health = TPS and CPU green / yellow / red by the limits below (others use value-color). Tablist = the colours the tab list gives them. Plain = value-color for all.")
        .defaultValue(ColorBy.Health)
        .build());

    private final Setting<Double> tpsGood = sgLimits.add(new DoubleSetting.Builder()
        .name("tps-good")
        .description("TPS at or above this is green (20 = no lag).")
        .defaultValue(19).range(0, 20).sliderRange(10, 20)
        .visible(() -> colorBy.get() == ColorBy.Health)
        .build());

    private final Setting<Double> tpsBad = sgLimits.add(new DoubleSetting.Builder()
        .name("tps-bad")
        .description("TPS below this is red; between the two, yellow.")
        .defaultValue(15).range(0, 20).sliderRange(5, 20)
        .visible(() -> colorBy.get() == ColorBy.Health)
        .build());

    private final Setting<Integer> cpuWarn = sgLimits.add(new IntSetting.Builder()
        .name("cpu-warn")
        .description("CPU % at or above this is yellow.")
        .defaultValue(50).range(0, 100).sliderRange(0, 100)
        .visible(() -> colorBy.get() == ColorBy.Health)
        .build());

    private final Setting<Integer> cpuBad = sgLimits.add(new IntSetting.Builder()
        .name("cpu-bad")
        .description("CPU % at or above this is red (the plot is close to its limit).")
        .defaultValue(80).range(0, 100).sliderRange(0, 100)
        .visible(() -> colorBy.get() == ColorBy.Health)
        .build());

    private final Setting<SettingColor> labelColor = sgLimits.add(new ColorSetting.Builder()
        .name("label-color")
        .defaultValue(new SettingColor(170, 170, 170))
        .build());

    private final Setting<SettingColor> valueColor = sgLimits.add(new ColorSetting.Builder()
        .name("value-color")
        .defaultValue(new SettingColor(220, 220, 220))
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

    private Map<String, Pattern> patterns;
    private final Map<String, String> values = new LinkedHashMap<>();
    private final Map<String, Integer> tabColors = new LinkedHashMap<>();
    private long readAt;

    public PlotPerformanceHud() {
        super(INFO);
    }

    private Map<String, Pattern> patterns() {
        if (patterns == null) {
            patterns = new LinkedHashMap<>();
            for (String f : fields.get())
                if (!f.isBlank()) patterns.put(f.strip(), Pattern.compile("(?i)\\b" + Pattern.quote(f.strip()) + "\\W{0,4}([+-]?[\\d,]*\\.?\\d+\\s?%?)"));
        }
        return patterns;
    }

    private void read() {
        long now = System.currentTimeMillis();
        if (now - readAt < 500) return;
        readAt = now;
        values.clear();
        tabColors.clear();
        // header and footer with each character's colour
        StringBuilder sb = new StringBuilder();
        List<Integer> cols = new ArrayList<>();
        for (var c : List.of(ServerInfo.tabHeaderText, ServerInfo.tabFooterText)) {
            if (sb.length() > 0) { sb.append('\n'); cols.add(-1); }
            c.visit((style, s) -> {
                int col = style.getColor() == null ? -1 : style.getColor().getValue();
                sb.append(s);
                for (int k = 0; k < s.length(); k++) cols.add(col);
                return java.util.Optional.empty();
            }, net.minecraft.network.chat.Style.EMPTY);
        }
        String text = sb.toString();
        for (var e : patterns().entrySet()) {
            Matcher m = e.getValue().matcher(text);
            if (!m.find()) continue;
            values.put(e.getKey(), m.group(1).strip());
            int at = m.start(1);
            if (at < cols.size() && cols.get(at) >= 0) tabColors.put(e.getKey(), cols.get(at));
        }
    }

    private static double num(String v) {
        try { return Double.parseDouble(v.replace(",", "").replace("%", "").trim()); } catch (NumberFormatException e) { return Double.NaN; }
    }

    private Color colorOf(String field, String v) {
        switch (colorBy.get()) {
            case Tablist -> {
                Integer c = tabColors.get(field);
                if (c != null) return new Color((c >> 16) & 255, (c >> 8) & 255, c & 255, 255);
            }
            case Health -> {
                double n = num(v);
                if (Double.isNaN(n)) break;
                String f = field.toLowerCase(Locale.ROOT);
                if (f.equals("tps")) return n >= tpsGood.get() ? StatusHud.ON : n >= tpsBad.get() ? StatusHud.WARN : StatusHud.BAD;
                if (f.equals("cpu")) return n >= cpuBad.get() ? StatusHud.BAD : n >= cpuWarn.get() ? StatusHud.WARN : StatusHud.ON;
            }
            default -> {}
        }
        return valueColor.get();
    }

    @Override
    public void render(HudRenderer renderer) {
        read();
        if (values.isEmpty() && hideOff.get() && !isInEditor()) { setSize(0, 0); return; }
        Rows rows = new Rows();
        List<String> shown = new ArrayList<>(patterns().keySet());
        if (layout.get() == Layout.OneLine) {
            List<Rows.Seg> segs = new ArrayList<>();
            if (title.get()) segs.add(new Rows.Seg("Plot  ", labelColor.get()));
            for (int i = 0; i < shown.size(); i++) {
                String f = shown.get(i), v = values.getOrDefault(f, "?");
                if (i > 0) segs.add(new Rows.Seg(" · ", labelColor.get()));
                segs.add(new Rows.Seg(f + " ", labelColor.get()));
                segs.add(new Rows.Seg(v, colorOf(f, v)));
            }
            rows.segments(segs);
        } else {
            if (title.get()) rows.text("Plot", labelColor.get());
            for (String f : shown) {
                String v = values.getOrDefault(f, "?");
                rows.segments(List.of(new Rows.Seg(f + ": ", labelColor.get()), new Rows.Seg(v, colorOf(f, v))));
            }
        }
        rows.draw(this, renderer, shadow.get(), scale.get(), alignment.get());
    }
}
