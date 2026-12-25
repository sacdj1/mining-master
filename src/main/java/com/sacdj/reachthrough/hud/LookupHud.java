package com.sacdj.reachthrough.hud;

import com.sacdj.reachthrough.ItemLooks;
import com.sacdj.reachthrough.commands.LookupCommand;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.ColorSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.hud.Hud;
import meteordevelopment.meteorclient.systems.hud.HudElement;
import meteordevelopment.meteorclient.systems.hud.HudElementInfo;
import meteordevelopment.meteorclient.systems.hud.HudRenderer;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;

import java.util.ArrayList;
import java.util.List;

/** What .lookup found for the last item looked up, kept on screen instead of printed in chat. */
public class LookupHud extends HudElement {
    public static final HudElementInfo<LookupHud> INFO = new HudElementInfo<>(StatusHud.GROUP, "lookup",
        "What .lookup <item> found (recipes, Processor, block drops, sell value, used in), kept on screen instead of printed in chat. .lookup clear hides it.", LookupHud::new);

    private static String query;
    private static long shownAt;
    private static LookupCommand.Result cached;
    private static long cachedAt;

    private final SettingGroup sg = settings.getDefaultGroup();

    private final Setting<Boolean> chatToo = sg.add(new BoolSetting.Builder()
        .name("also-print-in-chat")
        .description("Print .lookup in chat as well (with this element off, it always goes to chat).")
        .defaultValue(false)
        .build());

    private final Setting<Integer> hideAfter = sg.add(new IntSetting.Builder()
        .name("hide-after-seconds")
        .description("Hide the lookup this long after it was shown (0 = keep it until .lookup clear or the next lookup).")
        .defaultValue(0)
        .range(0, 3600)
        .sliderRange(0, 120)
        .build());

    private final Setting<Boolean> showWorth = sg.add(new BoolSetting.Builder()
        .name("show-sell-value")
        .defaultValue(true)
        .build());

    private final Setting<Integer> maxUsedIn = sg.add(new IntSetting.Builder()
        .name("max-used-in")
        .description("How many \"used in\" items to list (0 = none).")
        .defaultValue(6)
        .range(0, 40)
        .sliderRange(0, 20)
        .build());

    private final Setting<Integer> wrap = sg.add(new IntSetting.Builder()
        .name("wrap-width")
        .description("Break lines longer than this many characters (0 = never).")
        .defaultValue(60)
        .range(0, 300)
        .sliderRange(20, 150)
        .build());

    private final Setting<SettingColor> titleColor = sg.add(new ColorSetting.Builder()
        .name("title-color")
        .defaultValue(new SettingColor(255, 200, 60))
        .build());

    private final Setting<SettingColor> textColor = sg.add(new ColorSetting.Builder()
        .name("text-color")
        .defaultValue(new SettingColor(220, 220, 220))
        .build());

    private final Setting<Boolean> shadow = sg.add(new BoolSetting.Builder()
        .name("shadow")
        .defaultValue(true)
        .build());

    private final Setting<Double> scale = sg.add(new DoubleSetting.Builder()
        .name("scale")
        .defaultValue(1)
        .range(0.5, 3)
        .sliderRange(0.5, 2)
        .build());

    private final Setting<meteordevelopment.meteorclient.systems.hud.Alignment> alignment = Rows.alignmentSetting(sg);

    public LookupHud() {
        super(INFO);
    }

    private static LookupHud active() {
        Hud hud = Hud.get();
        if (hud == null || !hud.active) return null;
        for (HudElement e : hud) if (e.isActive() && e instanceof LookupHud l) return l;
        return null;
    }

    /** Puts a lookup on the element (null clears it); true if an element is on to show it. */
    public static boolean show(String q) {
        query = q;
        shownAt = System.currentTimeMillis();
        cached = null;
        return active() != null;
    }

    public static boolean alsoChat() {
        LookupHud l = active();
        return l == null || l.chatToo.get();
    }

    @Override
    public void render(HudRenderer r) {
        Rows rows = new Rows();
        boolean expired = hideAfter.get() > 0 && System.currentTimeMillis() - shownAt > hideAfter.get() * 1000L;
        if (query == null || expired) {
            if (!isInEditor()) { setSize(0, 0); return; }
            rows.text("Lookup (.lookup <item>)", titleColor.get());
            rows.draw(this, r, shadow.get(), scale.get(), alignment.get());
            return;
        }
        long now = System.currentTimeMillis();
        if (cached == null || now - cachedAt > 1000) { cached = LookupCommand.find(query); cachedAt = now; } // learning may add to it
        LookupCommand.Result res = cached;
        rows.icons(List.of(new Rows.Icon(ItemLooks.byName(res.name()), "How to get " + res.name(), titleColor.get())));
        for (String w : res.ways()) line(rows, w);
        if (res.ways().isEmpty()) line(rows, LookupCommand.NOT_KNOWN);
        if (showWorth.get() && res.worth() > 0) line(rows, "Sells for " + com.sacdj.reachthrough.modules.ItemInfo.money(res.worth()));
        int max = maxUsedIn.get();
        List<String> used = res.usedIn();
        if (max > 0 && !used.isEmpty())
            line(rows, "Used in: " + String.join(", ", used.subList(0, Math.min(max, used.size()))) + (used.size() > max ? " +" + (used.size() - max) + " more" : ""));
        rows.draw(this, r, shadow.get(), scale.get(), alignment.get());
    }

    private void line(Rows rows, String text) {
        for (String l : wrapped(text, wrap.get())) rows.text(l, textColor.get());
    }

    private static List<String> wrapped(String text, int width) {
        List<String> out = new ArrayList<>();
        if (width <= 0 || text.length() <= width) { out.add(text); return out; }
        StringBuilder cur = new StringBuilder();
        for (String word : text.split(" ")) {
            if (cur.length() > 0 && cur.length() + 1 + word.length() > width) {
                out.add(cur.toString());
                cur = new StringBuilder("  ");
            }
            if (cur.length() > 0 && !cur.toString().isBlank()) cur.append(' ');
            cur.append(word);
        }
        if (!cur.toString().isBlank()) out.add(cur.toString());
        return out;
    }
}
