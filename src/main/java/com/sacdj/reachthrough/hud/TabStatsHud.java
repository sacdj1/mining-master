package com.sacdj.reachthrough.hud;

import com.sacdj.reachthrough.ServerInfo;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.ColorSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.StringListSetting;
import meteordevelopment.meteorclient.systems.hud.HudElement;
import meteordevelopment.meteorclient.systems.hud.HudElementInfo;
import meteordevelopment.meteorclient.systems.hud.HudRenderer;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tab List Stats: your stats from the tab list (Break Power, Break Speed, Luck...) on screen, so you don't have to
 * hold Tab. Read from the tab list's header, footer and rows. Mining Masters writes them as a number then a symbol
 * ("7.901 \u26CF    4 \u2600    108 \u2663": Break Speed, Break Power, Luck), with no names; a stat can also be found as
 * "its name, then its number".
 */
public class TabStatsHud extends HudElement {
    public static final HudElementInfo<TabStatsHud> INFO = new HudElementInfo<>(StatusHud.GROUP, "tab-stats",
        "Your stats from the tab list (Break Power, Break Speed, Luck...) without holding Tab.", TabStatsHud::new);

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("Mining Master");

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<List<String>> stats = sgGeneral.add(new StringListSetting.Builder()
        .name("stats")
        .description("The stats to show, as Name=symbol: read as the number in front of that symbol in the tab list (Break Speed \u26CF, Break Power \u2600 and Luck \u2663 know their symbol already). Without a symbol, the name followed by its number is looked for.")
        .defaultValue(List.of("Break Power=\u2600", "Break Speed=\u26CF", "Luck=\u2663"))
        .onChanged(v -> patterns = null)
        .build());

    private final Setting<Boolean> showMissing = sgGeneral.add(new BoolSetting.Builder()
        .name("show-missing")
        .description("Show a stat as \"?\" when the tab list doesn't have it (yet).")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> showSymbols = sgGeneral.add(new BoolSetting.Builder()
        .name("show-symbols")
        .description("Put each stat's symbol (\u2600 Break Power, \u26CF Break Speed, \u2663 Luck, or the one after = in the stats list) in front of it.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> showNames = sgGeneral.add(new BoolSetting.Builder()
        .name("show-names")
        .description("Write each stat's name (off: only the symbol and the number).")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> tablistColors = sgGeneral.add(new BoolSetting.Builder()
        .name("tablist-colors")
        .description("Each stat takes the colour its symbol has in the tab list (falls back to the colours below when it has none).")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> showNew = sgGeneral.add(new BoolSetting.Builder()
        .name("show-new-stats")
        .description("Stats in the tab list that aren't in the stats list (a number then a symbol, e.g. one the plot just added) are shown too, by their symbol; each new one is written to the log once.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> colorCoded = sgGeneral.add(new BoolSetting.Builder()
        .name("color-coded")
        .description("Each of Break Power, Break Speed and Luck has its own colour (symbol and number). Off: every number uses value-color.")
        .defaultValue(true)
        .build());

    private final Setting<SettingColor> powerColor = sgGeneral.add(new ColorSetting.Builder()
        .name("break-power-color")
        .defaultValue(new SettingColor(255, 170, 40))
        .visible(colorCoded::get)
        .build());

    private final Setting<SettingColor> speedColor = sgGeneral.add(new ColorSetting.Builder()
        .name("break-speed-color")
        .defaultValue(new SettingColor(85, 200, 255))
        .visible(colorCoded::get)
        .build());

    private final Setting<SettingColor> luckColor = sgGeneral.add(new ColorSetting.Builder()
        .name("luck-color")
        .defaultValue(new SettingColor(85, 255, 120))
        .visible(colorCoded::get)
        .build());

    private final Setting<SettingColor> labelColor = sgGeneral.add(new ColorSetting.Builder()
        .name("label-color")
        .defaultValue(new SettingColor(170, 170, 170))
        .build());

    private final Setting<SettingColor> valueColor = sgGeneral.add(new ColorSetting.Builder()
        .name("value-color")
        .description("The numbers' colour (with color-coded on: only stats without their own colour).")
        .defaultValue(new SettingColor(255, 215, 80))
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
    private final Map<String, String> symbols = new LinkedHashMap<>();
    /** Stat name -> the colour its symbol has in the tab list; the same for the extra stats, by symbol. */
    private final Map<String, Integer> statColors = new java.util.HashMap<>(), extraColors = new java.util.HashMap<>();
    /** Stats found by their symbol only: symbol -> value, in tab list order. */
    private final Map<String, String> extra = new LinkedHashMap<>();
    private final java.util.Set<String> loggedNew = new java.util.HashSet<>();
    /** A number, a few spaces, then one symbol character (not a letter, digit or money / percent sign). */
    private static final Pattern ANY = Pattern.compile(NUMBER_RAW() + "[ \\t]{0,3}([^\\p{L}\\p{N}\\s\u00A2%,.:;+\\-()\\[\\]|/*#'\"!?<>=])");

    private static String NUMBER_RAW() { return "([+-]?[\\d,]*\\.?\\d+\\s?(?:%|x)?)"; }
    private final Map<String, String> last = new LinkedHashMap<>();
    private long readAt;
    private boolean dumped;

    public TabStatsHud() {
        super(INFO);
    }

    /** The symbols Mining Masters puts after each stat's number in the tab list. */
    private static final Map<String, String> KNOWN = Map.of("break speed", "\u26CF", "break power", "\u2600", "luck", "\u2663");
    private static final String NUMBER = "([+-]?[\\d,]*\\.?\\d+\\s?(?:%|x)?)";

    private Map<String, Pattern> patterns() {
        if (patterns == null) {
            patterns = new LinkedHashMap<>();
            symbols.clear();
            for (String s : stats.get()) {
                if (s.isBlank()) continue;
                int eq = s.indexOf('=');
                String name = (eq >= 0 ? s.substring(0, eq) : s).strip();
                String symbol = eq >= 0 ? s.substring(eq + 1).strip() : KNOWN.getOrDefault(name.toLowerCase(Locale.ROOT), "");
                if (name.isEmpty()) continue;
                symbols.put(name, symbol);
                if (!symbol.isEmpty())
                    // the number, a few spaces, then the symbol ("7.901 \u26CF")
                    patterns.put(name, Pattern.compile(NUMBER + "[ \\t]{0,3}" + Pattern.quote(symbol)));
                else
                    // the name, a few non-digit characters (": ", " » ", an icon), then the number (with , . % + x)
                    patterns.put(name, Pattern.compile("(?i)" + Pattern.quote(name) + "[^\\d\\n+-]{0,6}" + NUMBER));
            }
        }
        return patterns;
    }

    /** All the tab list's text: header, footer and every row's shown name. */
    private static String tabText() {
        Minecraft mc = Minecraft.getInstance();
        StringBuilder sb = new StringBuilder(ServerInfo.tabHeader).append('\n').append(ServerInfo.tabFooter);
        if (mc.getConnection() != null) {
            for (PlayerInfo p : mc.getConnection().getListedOnlinePlayers()) {
                if (p.getTabListDisplayName() != null) sb.append('\n').append(p.getTabListDisplayName().getString());
            }
        }
        return sb.toString();
    }

    /** The tab list's text and, for each character, its colour (-1 = none): header, footer, then every row. */
    private String styledText(List<Integer> cols) {
        StringBuilder sb = new StringBuilder();
        List<net.minecraft.network.chat.Component> parts = new ArrayList<>(List.of(ServerInfo.tabHeaderText, ServerInfo.tabFooterText));
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() != null) for (PlayerInfo p : mc.getConnection().getListedOnlinePlayers())
            if (p.getTabListDisplayName() != null) parts.add(p.getTabListDisplayName());
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) { sb.append('\n'); cols.add(-1); }
            parts.get(i).visit((style, str) -> {
                int c = style.getColor() == null ? -1 : style.getColor().getValue();
                sb.append(str);
                for (int k = 0; k < str.length(); k++) cols.add(c);
                return java.util.Optional.empty();
            }, net.minecraft.network.chat.Style.EMPTY);
        }
        return sb.toString();
    }

    /** Re-read twice a second. */
    private void read() {
        long now = System.currentTimeMillis();
        if (now - readAt < 500) return;
        readAt = now;
        List<Integer> cols = new ArrayList<>();
        String text = styledText(cols);
        if (text.isBlank()) text = tabText(); // nothing styled yet
        last.clear();
        statColors.clear();
        for (Map.Entry<String, Pattern> e : patterns().entrySet()) {
            Matcher m = e.getValue().matcher(text);
            if (!m.find()) continue;
            last.put(e.getKey(), m.group(1).strip());
            String sym = symbols.getOrDefault(e.getKey(), "");
            int at = sym.isEmpty() ? -1 : m.end() - sym.length();
            if (at >= 0 && at < cols.size() && cols.get(at) >= 0) statColors.put(e.getKey(), cols.get(at));
        }
        // stats the list doesn't know: a number then a symbol nobody has claimed
        extra.clear();
        extraColors.clear();
        if (showNew.get()) {
            java.util.Set<String> mine = new java.util.HashSet<>(symbols.values());
            Matcher m = ANY.matcher(text);
            while (m.find()) {
                String sym = m.group(2);
                if (mine.contains(sym) || extra.containsKey(sym)) continue;
                extra.put(sym, m.group(1).strip());
                int at = m.start(2);
                if (at < cols.size() && cols.get(at) >= 0) extraColors.put(sym, cols.get(at));
                if (loggedNew.add(sym)) LOG.info("Tab List Stats: new stat in the tab list: {} {} (add it to stats as Name={})", m.group(1).strip(), sym, sym);
            }
        }
        // Nothing found while on the plot: write the tab list to the log once, so the format can be looked at.
        if (last.isEmpty() && !dumped && ServerInfo.onPlot() && text.length() > 2) {
            dumped = true;
            LOG.info("Tab List Stats: none of {} found in the tab list:\n{}", stats.get(), text.length() > 4000 ? text.substring(0, 4000) : text);
        }
    }

    private static meteordevelopment.meteorclient.utils.render.color.Color rgb(int rgb) {
        return new meteordevelopment.meteorclient.utils.render.color.Color((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255, 255);
    }

    /** The colour the stat's symbol has in the tab list (tablist-colors), else the stat's own colour. */
    private meteordevelopment.meteorclient.utils.render.color.Color colorOf(String name, Integer tabColor) {
        if (tablistColors.get() && tabColor != null) return rgb(tabColor);
        return colorOf(name);
    }

    /** The stat's own colour (color-coded), else value-color. */
    private SettingColor colorOf(String name) {
        if (colorCoded.get()) switch (name.toLowerCase(Locale.ROOT)) {
            case "break power": return powerColor.get();
            case "break speed": return speedColor.get();
            case "luck": return luckColor.get();
            default: break;
        }
        return valueColor.get();
    }

    @Override
    public void render(HudRenderer renderer) {
        read();
        Rows rows = new Rows();
        for (String name : patterns().keySet()) {
            String v = last.get(name);
            if (v == null && !showMissing.get()) continue;
            var c = colorOf(name, statColors.get(name));
            String sym = showSymbols.get() ? symbols.getOrDefault(name, "") : "";
            List<Rows.Seg> segs = new ArrayList<>();
            if (!sym.isEmpty()) segs.add(new Rows.Seg(sym + " ", c));
            if (showNames.get() || sym.isEmpty()) segs.add(new Rows.Seg(name + ": ", labelColor.get()));
            segs.add(new Rows.Seg(v == null ? "?" : v, c));
            rows.segments(segs);
        }
        for (var e : extra.entrySet()) {
            var c = colorOf("", extraColors.get(e.getKey()));
            rows.segments(List.of(new Rows.Seg(e.getKey() + " ", c), new Rows.Seg(e.getValue(), c)));
        }
        if (isInEditor() && patterns().isEmpty()) rows.text("Tab List Stats", labelColor.get());
        rows.draw(this, renderer, shadow.get(), scale.get(), alignment.get());
    }
}
