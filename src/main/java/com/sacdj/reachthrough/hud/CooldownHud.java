package com.sacdj.reachthrough.hud;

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
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemCooldowns;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** The held item's cooldown (snowballs etc.): its icon, a bar that empties as the cooldown runs out, and the time left. */
public class CooldownHud extends HudElement {
    /** Cooldown group -> its length in ticks (from ItemCooldownsMixin). */
    public static final Map<Identifier, Integer> DURATIONS = new ConcurrentHashMap<>();

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Boolean> hideReady = sgGeneral.add(new BoolSetting.Builder()
        .name("hide-when-ready")
        .description("Only show while the held item is on cooldown.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> offhand = sgGeneral.add(new BoolSetting.Builder()
        .name("offhand-too")
        .description("If the main hand has no cooldown, show the offhand's.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> icon = sgGeneral.add(new BoolSetting.Builder()
        .name("icon")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> time = sgGeneral.add(new BoolSetting.Builder()
        .name("time-left")
        .description("Seconds left after the bar.")
        .defaultValue(true)
        .build());

    private final Setting<Integer> barWidth = sgGeneral.add(new IntSetting.Builder()
        .name("bar-width")
        .defaultValue(80)
        .range(20, 300)
        .sliderRange(20, 200)
        .build());

    private final Setting<SettingColor> barColor = sgGeneral.add(new ColorSetting.Builder()
        .name("bar-color")
        .defaultValue(new SettingColor(110, 190, 255, 255))
        .build());

    private final Setting<SettingColor> backColor = sgGeneral.add(new ColorSetting.Builder()
        .name("background-color")
        .defaultValue(new SettingColor(0, 0, 0, 120))
        .build());

    private final Setting<SettingColor> textColor = sgGeneral.add(new ColorSetting.Builder()
        .name("text-color")
        .defaultValue(new SettingColor(255, 255, 255, 255))
        .visible(time::get)
        .build());

    private final Setting<Boolean> shadow = sgGeneral.add(new BoolSetting.Builder()
        .name("shadow")
        .defaultValue(true)
        .build());

    private final Setting<Double> scale = sgGeneral.add(new DoubleSetting.Builder()
        .name("scale")
        .defaultValue(1)
        .range(0.5, 4)
        .sliderRange(0.5, 3)
        .build());

    public CooldownHud(HudElementInfo<?> info) {
        super(info);
    }

    @Override
    public void render(HudRenderer r) {
        Minecraft mc = Minecraft.getInstance();
        ItemStack stack = ItemStack.EMPTY;
        float pct = 0;
        int total = 0;
        if (mc.player != null) {
            ItemCooldowns cds = mc.player.getCooldowns();
            float pt = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
            stack = mc.player.getMainHandItem();
            pct = stack.isEmpty() ? 0 : cds.getCooldownPercent(stack, pt);
            if (pct <= 0 && offhand.get()) {
                ItemStack off = mc.player.getOffhandItem();
                float p2 = off.isEmpty() ? 0 : cds.getCooldownPercent(off, pt);
                if (p2 > 0) { stack = off; pct = p2; }
            }
            if (pct > 0) total = DURATIONS.getOrDefault(cds.getCooldownGroup(stack), 0);
        }
        boolean demo = false;
        if (pct <= 0) {
            if (isInEditor()) { demo = true; stack = new ItemStack(Items.SNOWBALL); pct = 0.6f; total = 20; }
            else if (hideReady.get() || stack.isEmpty()) { setSize(0, 0); return; }
        }

        double s = scale.get();
        // The HUD draws in window pixels; text is scaled up by the GUI scale and items aren't, so size everything
        // from the text: u = one GUI pixel at this scale.
        double u = r.textHeight(false, s) / 9.0;
        double x = this.x, y = this.y, h = 16 * u;
        double cx = x;
        if (icon.get() && !stack.isEmpty()) {
            r.item(stack, (int) Math.round(x), (int) Math.round(y), (float) u, false);
            cx += 20 * u;
        }
        double bw = barWidth.get() * u, bh = 6 * u, by = y + (h - bh) / 2;
        r.quad(cx, by, bw, bh, backColor.get());
        if (pct > 0) r.quad(cx, by, bw * pct, bh, barColor.get());
        cx += bw;
        if (time.get()) {
            String t = pct <= 0 ? "Ready" : total > 0 ? String.format(Locale.ROOT, "%.1fs", pct * total / 20.0) : Math.round(pct * 100) + "%";
            double th = r.textHeight(shadow.get(), s * 0.9);
            cx += 4 * u;
            r.text(t, cx, y + (h - th) / 2, demo ? new Color(textColor.get()).a(160) : textColor.get(), shadow.get(), s * 0.9);
            cx += r.textWidth(t, shadow.get(), s * 0.9);
        }
        setSize(cx - x, h);
    }
}
