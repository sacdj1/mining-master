package com.sacdj.reachthrough.hud;

import com.sacdj.reachthrough.modules.BlockGuard;
import com.sacdj.reachthrough.modules.BreakGuard;
import com.sacdj.reachthrough.modules.DirtShovel;
import com.sacdj.reachthrough.modules.FallPreventer;
import com.sacdj.reachthrough.modules.LayerGuard;
import com.sacdj.reachthrough.modules.LineGuard;
import com.sacdj.reachthrough.modules.ShovelGuard;
import com.sacdj.reachthrough.modules.SnowShovel;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.hud.HudElement;
import meteordevelopment.meteorclient.systems.hud.HudElementInfo;
import meteordevelopment.meteorclient.systems.hud.HudRenderer;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.ArrayList;
import java.util.List;

/** Guards: one line per guard (on / off and what it's doing now), and which guards stop the block you're aiming at. */
public class GuardsHud extends HudElement {
    public static final HudElementInfo<GuardsHud> INFO = new HudElementInfo<>(StatusHud.GROUP, "guards",
        "What every guard is doing: on/off, its limit, and which guards stop the block you're aiming at.", GuardsHud::new);

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Boolean> showOff = sgGeneral.add(new BoolSetting.Builder()
        .name("show-guards-that-are-off")
        .description("Also list the guards that are turned off (greyed out).")
        .defaultValue(false)
        .build());

    private final Setting<Boolean> showAimed = sgGeneral.add(new BoolSetting.Builder()
        .name("show-aimed-block")
        .description("A line saying whether the block you're aiming at can be broken, and which guards stop it.")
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

    public GuardsHud() {
        super(INFO);
    }

    private static <T extends Module> T mod(Class<T> c) {
        Modules m = Modules.get();
        return m == null ? null : m.get(c);
    }

    private void line(List<StatusHud.Line> out, Module m, String what, meteordevelopment.meteorclient.utils.render.color.Color color) {
        if (m == null) return;
        if (!m.isActive()) {
            if (showOff.get()) out.add(new StatusHud.Line(m.title + ": off", StatusHud.OFF));
            return;
        }
        out.add(new StatusHud.Line(m.title + ": " + what, color));
    }

    private List<StatusHud.Line> lines() {
        List<StatusHud.Line> out = new ArrayList<>();
        Minecraft mc = Minecraft.getInstance();
        boolean inGame = mc.player != null && mc.level != null;
        BlockPos under = inGame ? BlockPos.containing(mc.player.getX(), mc.player.getBoundingBox().minY - 0.5, mc.player.getZ()) : null;

        FallPreventer fp = mod(FallPreventer.class);
        if (fp != null) {
            boolean stop = inGame && fp.isActive() && FallPreventer.blocks(under, false);
            line(out, fp, fp.getInfoString() + (stop ? " · won't mine under you" : ""), stop ? StatusHud.ALERT : StatusHud.ON);
        }
        LayerGuard lg = mod(LayerGuard.class);
        if (lg != null) {
            String info = inGame ? lg.getInfoString() : null;
            line(out, lg, info == null ? "on" : info, LayerGuard.lifted() ? StatusHud.ALERT : StatusHud.ON);
        }
        LineGuard ln = mod(LineGuard.class);
        if (ln != null) {
            String info = inGame ? ln.getInfoString() : null;
            line(out, ln, info == null ? "on" : "only the line " + info, StatusHud.ON);
        }
        BlockGuard bg = mod(BlockGuard.class);
        if (bg != null) {
            int n = bg.listSize();
            if (bg.bypassing()) line(out, bg, "BYPASS (key held)", StatusHud.ALERT);
            else line(out, bg, n == 0 ? "list empty, does nothing" : "only " + n + " block" + (n == 1 ? "" : "s") + " breakable", n == 0 ? StatusHud.WARN : StatusHud.ON);
        }
        BreakGuard br = mod(BreakGuard.class);
        if (br != null) {
            boolean wait = br.waitingForRelease();
            line(out, br, wait ? "let go to break the next block" : "one block per click", wait ? StatusHud.WARN : StatusHud.ON);
        }
        for (Class<? extends ShovelGuard> c : List.of(SnowShovel.class, DirtShovel.class)) {
            ShovelGuard sg = mod(c);
            if (sg != null) line(out, sg, "on", StatusHud.ON);
        }

        if (showAimed.get() && inGame && mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            BlockPos p = hit.getBlockPos();
            List<String> by = new ArrayList<>();
            if (FallPreventer.blocks(p, false)) by.add(title(fp, "Fall Preventer"));
            if (LayerGuard.blocksBreaking(p)) by.add(title(lg, "Layer Guard"));
            if (LineGuard.blocksBreaking(p)) by.add(title(ln, "Line Guard"));
            if (BlockGuard.blocksBreaking(p)) by.add(title(bg, "Block Guard"));
            if (BreakGuard.blocksBreaking(p)) by.add(title(br, "Break Guard"));
            if (ShovelGuard.blocks(p, false)) by.add("Shovel Guard");
            out.add(by.isEmpty() ? new StatusHud.Line("Aimed block: free to break", StatusHud.INFO)
                : new StatusHud.Line("Aimed block: stopped by " + String.join(", ", by), StatusHud.BAD));
        }
        if (out.isEmpty()) out.add(new StatusHud.Line("Guards: none on", StatusHud.OFF));
        return out;
    }

    private static String title(Module m, String fallback) {
        return m != null ? m.title : fallback;
    }

    @Override
    public void render(HudRenderer renderer) {
        Rows rows = new Rows();
        for (StatusHud.Line l : lines()) rows.text(l.text(), l.color());
        rows.draw(this, renderer, shadow.get(), scale.get(), alignment.get());
    }
}
