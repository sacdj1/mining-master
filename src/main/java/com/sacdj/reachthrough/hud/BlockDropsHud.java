package com.sacdj.reachthrough.hud;

import com.sacdj.reachthrough.BlockDrops;
import com.sacdj.reachthrough.ItemLooks;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.ColorSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.hud.HudElement;
import meteordevelopment.meteorclient.systems.hud.HudElementInfo;
import meteordevelopment.meteorclient.systems.hud.HudRenderer;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.List;
import java.util.Map;

/** The drops found so far for the block you're aiming at (learned as you mine, see BlockDrops). */
public class BlockDropsHud extends HudElement {
    public static final HudElementInfo<BlockDropsHud> INFO = new HudElementInfo<>(StatusHud.GROUP, "block-drops",
        "The drops discovered so far for the block you're aiming at: each item, how often it dropped and how many.", BlockDropsHud::new);

    private final SettingGroup sg = settings.getDefaultGroup();

    private final Setting<Boolean> showChance = sg.add(new BoolSetting.Builder()
        .name("show-chance")
        .description("How often it dropped per block broken (%).")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> showAmount = sg.add(new BoolSetting.Builder()
        .name("show-amount")
        .description("How many come at a time on average when it drops.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> showBreaks = sg.add(new BoolSetting.Builder()
        .name("show-breaks")
        .description("How many of the block you've broken (what the chances are based on), in the title.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> showPower = sg.add(new BoolSetting.Builder()
        .name("show-breaking-power")
        .description("A line with your Break Power and what the block needs (learned as you mine: green = enough, red = too low, grey = not known yet).")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> showUndiscovered = sg.add(new BoolSetting.Builder()
        .name("show-when-nothing-found")
        .description("Aiming at a block with no drops found yet still shows its name and \"no drops found yet\".")
        .defaultValue(true)
        .build());

    private final Setting<Integer> maxItems = sg.add(new IntSetting.Builder()
        .name("max-items")
        .defaultValue(8)
        .range(1, 40)
        .sliderRange(1, 20)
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

    public BlockDropsHud() {
        super(INFO);
    }

    @Override
    public void render(HudRenderer r) {
        Minecraft mc = Minecraft.getInstance();
        BlockState st = null;
        if (mc.level != null && mc.hitResult instanceof BlockHitResult bh && bh.getType() == HitResult.Type.BLOCK) st = mc.level.getBlockState(bh.getBlockPos());
        Rows rows = new Rows();
        if (st == null || st.isAir()) {
            if (!isInEditor()) { setSize(0, 0); return; }
            rows.text("Block Drops (aim at a block)", titleColor.get());
            rows.draw(this, r, shadow.get(), scale.get(), alignment.get());
            return;
        }
        String id = BlockDrops.blockId(st);
        List<Map.Entry<String, BlockDrops.Drop>> list = BlockDrops.dropsOf(id);
        if (list.isEmpty() && !showUndiscovered.get() && !isInEditor()) { setSize(0, 0); return; }
        int breaks = BlockDrops.breaks(id);
        rows.text(st.getBlock().getName().getString() + (showBreaks.get() && breaks > 0 ? " (" + breaks + " broken)" : ""), titleColor.get());
        if (showPower.get()) {
            double you = com.sacdj.reachthrough.BlockPower.current();
            String need = com.sacdj.reachthrough.BlockPower.describe(id);
            String yours = Double.isNaN(you) ? "?" : (you == Math.rint(you) ? String.valueOf((long) you) : String.valueOf(you));
            meteordevelopment.meteorclient.utils.render.color.Color c = need == null ? StatusHud.OFF
                : com.sacdj.reachthrough.BlockPower.tooWeak(st) ? StatusHud.BAD : StatusHud.ON;
            rows.text("\u2600 Power " + yours + " \u00B7 " + (need == null ? "not known yet" : need), c);
        }
        if (list.isEmpty()) rows.text("No drops found yet", textColor.get());
        int n = 0;
        for (var e : list) {
            if (n++ >= maxItems.get()) break;
            BlockDrops.Drop d = e.getValue();
            StringBuilder t = new StringBuilder(e.getKey());
            if (showChance.get() && breaks > 0) t.append(String.format("  %s%%", trim(Math.min(100, 100.0 * d.times / breaks))));
            if (showAmount.get() && d.times > 0 && d.amount != d.times) t.append(String.format("  x%s", trim((double) d.amount / d.times)));
            rows.icons(List.of(new Rows.Icon(ItemLooks.byName(e.getKey()), t.toString(), textColor.get())));
        }
        if (list.size() > maxItems.get()) rows.text("+" + (list.size() - maxItems.get()) + " more", textColor.get());
        rows.draw(this, r, shadow.get(), scale.get(), alignment.get());
    }

    private static String trim(double v) {
        if (v >= 10) return String.valueOf(Math.round(v));
        String s = String.format(java.util.Locale.ROOT, "%.1f", v);
        return s.endsWith(".0") ? s.substring(0, s.length() - 2) : s;
    }
}
