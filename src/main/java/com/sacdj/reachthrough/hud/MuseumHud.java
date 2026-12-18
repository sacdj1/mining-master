package com.sacdj.reachthrough.hud;

import com.sacdj.reachthrough.MuseumProgress;
import com.sacdj.reachthrough.modules.ItemInfo;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.hud.HudElement;
import meteordevelopment.meteorclient.systems.hud.HudElementInfo;
import meteordevelopment.meteorclient.systems.hud.HudRenderer;
import meteordevelopment.meteorclient.utils.render.color.Color;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Museum progress (items and artifacts, from the Museum menu; else Item Info's index) and what you carry that it still lacks. */
public class MuseumHud extends HudElement {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Boolean> bar = sgGeneral.add(new BoolSetting.Builder()
        .name("bar")
        .description("A progress bar under the count.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> donatable = sgGeneral.add(new BoolSetting.Builder()
        .name("can-donate")
        .description("List the items in your inventory that aren't in the museum yet.")
        .defaultValue(true)
        .build());

    private final Setting<Integer> maxItems = sgGeneral.add(new IntSetting.Builder()
        .name("max-items")
        .description("How many of those to list (one per line).")
        .defaultValue(6)
        .range(1, 30)
        .sliderRange(1, 15)
        .visible(donatable::get)
        .build());

    private final Setting<Boolean> perCollection = sgGeneral.add(new BoolSetting.Builder()
        .name("collections")
        .description("A row per museum collection (one per mine): items in the museum / listed, from Item Info's index (flip through each collection's pages once). Locked collections show what unlocks them.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> hermit = sgGeneral.add(new BoolSetting.Builder()
        .name("hermit-score")
        .description("Also show your Hermit Score and Hermit Tag, the next tag and how much score it still needs (from the Museum menu's Museum Progression item).")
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

    private static final Color BAR_FG = new Color(110, 230, 110, 255);
    private static final Color GOLD = new Color(255, 200, 60);
    private static final Color ARTIFACT = new Color(200, 130, 255, 255);
    private static final Color HERMIT = new Color(203, 101, 255, 255);

    private final Setting<meteordevelopment.meteorclient.systems.hud.Alignment> alignment = Rows.alignmentSetting(sgGeneral);

    public MuseumHud(HudElementInfo<?> info) {
        super(info);
    }

    @Override
    public void render(HudRenderer r) {
        Rows rows = new Rows();
        ItemInfo ii = Huds.module(ItemInfo.class);
        boolean index = ii != null && ii.isActive();
        MuseumProgress.Progress p = MuseumProgress.get();
        if (p != null) {
            // The museum's own numbers (Museum menu -> Museum Progression): items and artifacts.
            String head = "Museum" + (p.totalPct() >= 0 ? ": " + trim(p.totalPct()) + "%" : "");
            rows.text(head, GOLD);
            if (p.items() >= 0) {
                rows.text("Items " + p.items() + "/" + p.itemsTotal(), p.items() >= p.itemsTotal() ? StatusHud.ON : StatusHud.INFO);
                if (bar.get() && p.itemsTotal() > 0) rows.bar((double) p.items() / p.itemsTotal(), BAR_FG);
            }
            if (p.artifacts() >= 0) {
                rows.text("Artifacts " + p.artifacts() + "/" + p.artifactsTotal(), p.artifacts() >= p.artifactsTotal() ? StatusHud.ON : ARTIFACT);
                if (bar.get() && p.artifactsTotal() > 0) rows.bar((double) p.artifacts() / p.artifactsTotal(), ARTIFACT);
            }
            if (hermit.get() && p.hermit() >= 0) {
                rows.text("Hermit Score " + p.hermit() + (p.hermitTag().isEmpty() ? "" : "  " + p.hermitTag()), HERMIT);
                if (!p.nextTag().isEmpty() && p.nextScore() > 0) {
                    int more = p.nextScore() - p.hermit();
                    rows.text(more > 0 ? "Next " + p.nextTag() + " at " + p.nextScore() + ": " + more + " to go"
                        : "Next " + p.nextTag() + ": reached, open the Museum", more > 0 ? StatusHud.INFO : StatusHud.ON);
                    if (bar.get() && p.nextScore() > 0) rows.bar(Math.min(1, (double) p.hermit() / p.nextScore()), HERMIT);
                }
            }
        } else if (index && ii.museumCounts()[0] + ii.museumCounts()[1] > 0) {
            int[] c = ii.museumCounts();
            int total = c[0] + c[1];
            rows.text("Museum items: " + c[0] + "/" + total + " (" + Math.round(100.0 * c[0] / total) + "%)", c[1] == 0 ? StatusHud.ON : GOLD);
            if (bar.get()) rows.bar((double) c[0] / total, BAR_FG);
            rows.text("Open the Museum once for artifacts", StatusHud.OFF);
        } else {
            rows.text("Museum: open the Museum menu once", StatusHud.WARN);
        }
        if (perCollection.get()) collectionRows(rows, index ? ii : null);
        if (donatable.get() && Minecraft.getInstance().player != null) {
            if (!index) rows.text("Can donate: turn Item Info on", StatusHud.OFF);
            else {
                Set<String> names = new LinkedHashSet<>();
                var inv = Minecraft.getInstance().player.getInventory();
                for (int i = 0; i < inv.getContainerSize(); i++) {
                    ItemStack st = inv.getItem(i);
                    if (!st.isEmpty() && ii.museumMissing(st)) names.add(st.getHoverName().getString().trim());
                }
                for (ItemStack st : com.sacdj.reachthrough.Backpacks.carriedItems())
                    if (ii.museumMissing(st)) names.add(st.getHoverName().getString().trim() + " (backpack)");
                if (!names.isEmpty()) {
                    List<String> list = new ArrayList<>(names);
                    rows.text("Can donate (" + list.size() + "):", StatusHud.ALERT);
                    int max = maxItems.get();
                    for (int i = 0; i < Math.min(max, list.size()); i++) rows.text(" • " + list.get(i), StatusHud.INFO);
                    if (list.size() > max) rows.text(" + " + (list.size() - max) + " more", StatusHud.OFF);
                }
            }
        }
        rows.draw(this, r, shadow.get(), scale.get(), alignment.get());
    }

    private void collectionRows(Rows rows, ItemInfo ii) {
        java.util.Map<String, int[]> counts = new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        if (ii != null) counts.putAll(ii.museumByCollection());
        // Artifacts have their own pages, but the Artifacts line above already counts them.
        boolean artifactLine = MuseumProgress.get() != null && MuseumProgress.get().artifacts() >= 0;
        if (artifactLine) { counts.remove("Artifact"); counts.remove("Artifacts"); }
        List<MuseumProgress.Collection> open = new ArrayList<>(), locked = new ArrayList<>();
        for (MuseumProgress.Collection c : MuseumProgress.collections()) (c.locked() ? locked : open).add(c);
        // Items the pages didn't tag with a mine: with only one open mine, they're its items.
        if (ii != null && open.size() == 1) {
            int[] u = ii.museumUncategorized();
            if (u[0] + u[1] > 0) counts.merge(open.get(0).name(), u, (a, b) -> new int[]{a[0] + b[0], a[1] + b[1]});
        }
        Set<String> shown = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (MuseumProgress.Collection c : open) {
            if (artifactLine && c.name().toLowerCase(java.util.Locale.ROOT).startsWith("artifact")) continue;
            shown.add(c.name());
            collectionRow(rows, c.name(), counts.get(c.name()), ii != null);
        }
        // Collections the index knows about that the Collections menu hasn't listed (yet).
        for (var e : counts.entrySet()) if (shown.add(e.getKey())) collectionRow(rows, e.getKey(), e.getValue(), true);
        for (MuseumProgress.Collection c : locked)
            rows.text("Locked mine" + (c.requirement().isEmpty() ? "" : ": needs " + c.requirement()), StatusHud.OFF);
    }


    private void collectionRow(Rows rows, String name, int[] c, boolean index) {
        if (c == null) {
            rows.text(name + (index ? ": flip through its pages once" : ""), StatusHud.OFF);
            return;
        }
        int total = c[0] + c[1];
        rows.text(name + " " + c[0] + "/" + total, c[1] == 0 ? StatusHud.ON : StatusHud.INFO);
        if (bar.get() && total > 0) rows.bar((double) c[0] / total, BAR_FG);
    }

    private static String trim(double d) {
        return d == Math.floor(d) ? Long.toString((long) d) : Double.toString(d);
    }
}
