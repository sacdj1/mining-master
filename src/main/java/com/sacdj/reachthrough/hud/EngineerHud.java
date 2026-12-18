package com.sacdj.reachthrough.hud;

import com.sacdj.reachthrough.Backpacks;
import com.sacdj.reachthrough.Engineer;
import com.sacdj.reachthrough.ItemLooks;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.hud.HudElement;
import meteordevelopment.meteorclient.systems.hud.HudElementInfo;
import meteordevelopment.meteorclient.systems.hud.HudRenderer;
import meteordevelopment.meteorclient.utils.render.color.Color;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/** The Engineer's current request (for the next Processor upgrade): the item, how many you have, what's handed in. */
public class EngineerHud extends HudElement {
    public static final HudElementInfo<EngineerHud> INFO = new HudElementInfo<>(StatusHud.GROUP, "engineer",
        "The Engineer's request for the next Processor upgrade: the item and how many you have (inventory and backpacks), deliveries left (from his sign) and what you've handed in so far.",
        EngineerHud::new);

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Boolean> hideWhenNone = sgGeneral.add(new BoolSetting.Builder()
        .name("hide-when-nothing-asked")
        .description("Hide the element until the Engineer has asked for something.")
        .defaultValue(false)
        .build());

    private final Setting<Boolean> countBackpacks = sgGeneral.add(new BoolSetting.Builder()
        .name("count-backpacks")
        .description("Count what's in the backpacks you carry (needs read-backpacks in GUI Helpers).")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> bar = sgGeneral.add(new BoolSetting.Builder()
        .name("bar")
        .description("A bar: how much of the request you have.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> showDelivered = sgGeneral.add(new BoolSetting.Builder()
        .name("handed-in")
        .description("List what you've handed in since the last upgrade.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> showAge = sgGeneral.add(new BoolSetting.Builder()
        .name("when")
        .description("How long ago he asked, and the upgrades seen.")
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

    private static final Color TITLE = new Color(255, 170, 60);
    private static final Color READY = new Color(110, 230, 110);
    private static final Color SHORT = new Color(255, 200, 60);

    public EngineerHud() {
        super(INFO);
    }

    @Override
    public void render(HudRenderer r) {
        Engineer.load();
        Rows rows = new Rows();
        if (Engineer.done) {
            if (hideWhenNone.get() && !isInEditor()) { setSize(0, 0); return; }
            rows.text("Engineer", TITLE);
            rows.text("Nothing more to bring: the Processor is fully upgraded", READY);
        } else if (Engineer.want == null) {
            if (hideWhenNone.get() && !isInEditor()) { setSize(0, 0); return; }
            rows.text("Engineer", TITLE);
            rows.text(Engineer.upgrades > 0 ? "Talk to him for the next request" : "Talk to the Engineer to see what he wants", StatusHud.OFF);
        } else {
            String name = Engineer.want;
            int need = Engineer.wantCount;
            int inv = 0, bag = 0;
            var mc = Minecraft.getInstance();
            if (mc.player != null) {
                var pinv = mc.player.getInventory();
                for (int i = 0; i < pinv.getContainerSize(); i++) {
                    ItemStack st = pinv.getItem(i);
                    if (!st.isEmpty() && same(st.getHoverName().getString(), name)) inv += st.getCount();
                }
            }
            if (countBackpacks.get()) for (var e : Backpacks.carriedCounts().entrySet()) if (same(e.getKey(), name)) bag += e.getValue();
            int have = inv + bag;
            rows.text("Engineer wants:", TITLE);
            ItemStack look = ItemLooks.byName(name);
            rows.icons(List.of(new Rows.Icon(look, name + " ×" + need, StatusHud.INFO)));
            String haveText = "Have " + have + (bag > 0 ? " (" + bag + " in backpacks)" : "");
            if (have >= need) rows.text(haveText + " ✔ ready" + (inv < need ? ": take " + (need - inv) + " out of a backpack" : ""), READY);
            else rows.text(haveText + ", need " + (need - have) + " more", have > 0 ? SHORT : StatusHud.ALERT);
            if (bar.get()) rows.bar(need <= 0 ? 1 : (double) have / need, have >= need ? READY : SHORT);
            if (showAge.get() && Engineer.wantAt > 0) rows.text("Asked " + Backpacks.agoText(Engineer.wantAt), StatusHud.OFF);
        }
        if (Engineer.done) { /* no deliveries left to count */ }
        else if (Engineer.left > 0) rows.text("Next upgrade in: " + Engineer.left + (Engineer.left == 1 ? " delivery" : " deliveries"), Engineer.left == 1 ? READY : StatusHud.INFO);
        else if (Engineer.left < 0) rows.text("Deliveries left: walk past his sign", StatusHud.OFF);
        if (showDelivered.get() && !Engineer.delivered.isEmpty())
            rows.text("Handed in: " + String.join(", ", Engineer.delivered), StatusHud.OFF);
        if (showAge.get() && Engineer.upgrades > 0)
            rows.text("Upgrades seen: " + Engineer.upgrades + (Engineer.upgradedAt > 0 ? " (last " + Backpacks.agoText(Engineer.upgradedAt) + ")" : ""), StatusHud.OFF);
        rows.draw(this, r, shadow.get(), scale.get(), alignment.get());
    }

    private static boolean same(String a, String b) {
        return a.replaceAll("\\p{Cf}", "").strip().equalsIgnoreCase(b.strip());
    }
}
