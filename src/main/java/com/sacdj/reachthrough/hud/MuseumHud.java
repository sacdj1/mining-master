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

    private final Setting<Boolean> hermit = sgGeneral.add(new BoolSetting.Builder()
        .name("hermit-score")
        .description("Also show your Hermit Score (from the Museum menu).")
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

    private static final Color BAR_FG = new Color(110, 230, 110, 255);
    private static final Color GOLD = new Color(255, 200, 60);
    private static final Color ARTIFACT = new Color(200, 130, 255, 255);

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
            if (hermit.get() && p.hermit() >= 0) rows.text("Hermit Score: " + p.hermit(), StatusHud.INFO);
        } else if (index && ii.museumCounts()[0] + ii.museumCounts()[1] > 0) {
            int[] c = ii.museumCounts();
            int total = c[0] + c[1];
            rows.text("Museum items: " + c[0] + "/" + total + " (" + Math.round(100.0 * c[0] / total) + "%)", c[1] == 0 ? StatusHud.ON : GOLD);
            if (bar.get()) rows.bar((double) c[0] / total, BAR_FG);
            rows.text("Open the Museum once for artifacts", StatusHud.OFF);
        } else {
            rows.text("Museum: open the Museum menu once", StatusHud.WARN);
        }
        if (donatable.get() && Minecraft.getInstance().player != null) {
            if (!index) rows.text("Can donate: turn Item Info on", StatusHud.OFF);
            else {
                Set<String> names = new LinkedHashSet<>();
                var inv = Minecraft.getInstance().player.getInventory();
                for (int i = 0; i < inv.getContainerSize(); i++) {
                    ItemStack st = inv.getItem(i);
                    if (!st.isEmpty() && ii.museumMissing(st)) names.add(st.getHoverName().getString().trim());
                }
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

    private static String trim(double d) {
        return d == Math.floor(d) ? Long.toString((long) d) : Double.toString(d);
    }
}
