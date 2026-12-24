package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.Notices;
import com.sacdj.reachthrough.ReachThroughAddon;
import com.sacdj.reachthrough.hud.StatusHud;
import meteordevelopment.meteorclient.events.entity.player.StartBreakingBlockEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;

/**
 * Keeps your mining in a straight line: only blocks inside a tunnel (default 1 wide, 2 tall) running straight ahead
 * from where you set it can be broken; everything else is protected. It guards your own (and every other
 * module's) mining; it never mines for you.
 *
 * Locked = the tunnel is fixed when you switch it on (or press set-line-key): start column, height and N/E/S/W
 * direction. Facing = it always runs from your current column in the direction you look (snapped to N/E/S/W).
 */
@Works(Works.Where.Anywhere)
@PlotSwitch(PlotSwitch.Mode.On)
public class LineGuard extends Module {
    public enum Mode { Locked, Facing }

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgRender = settings.createGroup("Render");

    private final Setting<Mode> mode = sgGeneral.add(new EnumSetting.Builder<Mode>()
        .name("mode")
        .description("Locked = a fixed tunnel set when you turn it on (or press set-line-key). Facing = always straight ahead of you, in the N/E/S/W direction you look.")
        .defaultValue(Mode.Facing)
        .onChanged(m -> relock())
        .build()
    );

    private final Setting<Keybind> setKey = sgGeneral.add(new KeybindSetting.Builder()
        .name("set-line-key")
        .description("Locked mode: start a new line from where you stand, in the direction you face.")
        .defaultValue(Keybind.none())
        .action(this::setFromKey)
        .build()
    );

    private final Setting<Keybind> bypassKey = sgGeneral.add(new KeybindSetting.Builder()
        .name("bypass-key")
        .description("Hold to mine anywhere for as long as the key is held.")
        .defaultValue(Keybind.none())
        .build()
    );

    private final Setting<Integer> width = sgGeneral.add(new IntSetting.Builder()
        .name("width")
        .description("Tunnel width in blocks (odd numbers stay centred on your column; even ones add the column to your right).")
        .defaultValue(1)
        .range(1, 9)
        .sliderRange(1, 5)
        .build()
    );

    private final Setting<Integer> height = sgGeneral.add(new IntSetting.Builder()
        .name("height")
        .description("Tunnel height in blocks (2 = player-sized).")
        .defaultValue(2)
        .range(1, 9)
        .sliderRange(1, 5)
        .build()
    );

    private final Setting<Integer> yOffset = sgGeneral.add(new IntSetting.Builder()
        .name("bottom-offset")
        .description("Tunnel bottom relative to the block you stand on: +1 = your feet level, 0 = also the block under you.")
        .defaultValue(1)
        .range(-3, 3)
        .sliderRange(-2, 2)
        .build()
    );

    private final Setting<Boolean> followHeight = sgGeneral.add(new BoolSetting.Builder()
        .name("follow-height")
        .description("Locked mode: the tunnel's height follows you up and down (stairs, drops). Off = it stays at the height it was set at.")
        .defaultValue(false)
        .visible(() -> mode.get() == Mode.Locked)
        .build()
    );

    private final Setting<Boolean> behind = sgGeneral.add(new BoolSetting.Builder()
        .name("allow-behind")
        .description("Locked mode: the line also runs backwards from where it was set (both directions).")
        .defaultValue(false)
        .visible(() -> mode.get() == Mode.Locked)
        .build()
    );

    private final Setting<Boolean> noInteract = sgGeneral.add(new BoolSetting.Builder()
        .name("no-interact-off-line")
        .description("Also block right-clicking blocks that are off the line.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> noSwing = sgGeneral.add(new BoolSetting.Builder()
        .name("no-swing-off-line")
        .description("Swallow left-clicks on blocks off the line completely (no arm swing), instead of just not breaking them.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> render = sgRender.add(new BoolSetting.Builder()
        .name("render")
        .description("Outline the tunnel.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> renderLength = sgRender.add(new IntSetting.Builder()
        .name("render-length")
        .description("How far ahead of you the tunnel is drawn.")
        .defaultValue(12)
        .range(1, 64)
        .sliderRange(4, 32)
        .visible(render::get)
        .build()
    );

    private final Setting<SettingColor> color = sgRender.add(new ColorSetting.Builder()
        .name("color")
        .defaultValue(new SettingColor(80, 200, 255, 25))
        .visible(render::get)
        .build()
    );

    private final Setting<SettingColor> lineColor = sgRender.add(new ColorSetting.Builder()
        .name("line-color")
        .defaultValue(new SettingColor(80, 200, 255, 200))
        .visible(render::get)
        .build()
    );

    /** Locked line: start column (x/z), bottom Y and direction. */
    private BlockPos start;
    private int startFloor;
    private Direction dir = Direction.NORTH;

    public LineGuard() {
        super(ReachThroughAddon.CATEGORY, "line-guard", "Only lets you break blocks in a straight tunnel ahead of you.");
    }

    @Override
    public void onActivate() {
        relock();
    }

    private void relock() {
        if (mc.player == null) return;
        start = mc.player.blockPosition();
        startFloor = LayerGuard.floorY(mc);
        dir = mc.player.getDirection();
        if (isActive() && mode.get() == Mode.Locked)
            Notices.overlay(this, "line set going " + dir.getName() + " from " + start.getX() + ", " + start.getZ());
    }

    private void setFromKey() {
        if (mc.player == null || !com.sacdj.reachthrough.ActivationWatchdog.keysFree()) return;
        if (!isActive()) toggle();
        else relock();
    }

    private static LineGuard instance() {
        Modules m = Modules.get();
        LineGuard lg = m == null ? null : m.get(LineGuard.class);
        return lg != null && lg.isActive() ? lg : null;
    }

    private boolean lifted() {
        return com.sacdj.reachthrough.ActivationWatchdog.keysFree() && bypassKey.get().isPressed();
    }

    /** Column the line runs along, bottom Y and direction right now. */
    private BlockPos origin() {
        BlockPos feet = mc.player.blockPosition();
        if (mode.get() == Mode.Facing || start == null) return feet;
        return followHeight.get() ? new BlockPos(start.getX(), feet.getY(), start.getZ()) : start;
    }

    private Direction direction() {
        return mode.get() == Mode.Facing || start == null ? mc.player.getDirection() : dir;
    }

    /** True if this block is inside the tunnel. */
    private boolean onLine(BlockPos p) {
        BlockPos o = origin();
        Direction d = direction();
        int bottom = LayerGuard.floorY(mc) + yOffset.get();
        if (mode.get() == Mode.Locked && !followHeight.get() && start != null) bottom = startFloor + yOffset.get();
        if (p.getY() < bottom || p.getY() >= bottom + height.get()) return false;

        // Along = distance ahead in the line's direction; side = offset across it.
        int along = (p.getX() - o.getX()) * d.getStepX() + (p.getZ() - o.getZ()) * d.getStepZ();
        Direction right = d.getClockWise();
        int side = (p.getX() - o.getX()) * right.getStepX() + (p.getZ() - o.getZ()) * right.getStepZ();
        int w = width.get();
        int lo = -(w - 1) / 2, hi = lo + w - 1;
        if (side < lo || side > hi) return false;
        boolean both = mode.get() == Mode.Locked && behind.get();
        return both || along >= 0;
    }

    // ---------------------------------------------------------------- queries used by other code

    /** True if Line Guard is on and this block is off the line. */
    public static boolean blocksBreaking(BlockPos pos) {
        LineGuard lg = instance();
        return lg != null && lg.mc.player != null && !lg.lifted() && !lg.onLine(pos);
    }

    /** True if a left-click on this block should be swallowed entirely (no swing). */
    public static boolean blocksLeftClick(BlockPos pos) {
        LineGuard lg = instance();
        return lg != null && lg.noSwing.get() && blocksBreaking(pos);
    }

    /** True if right-clicking this block should be stopped. */
    public static boolean blocksInteract(BlockPos pos) {
        LineGuard lg = instance();
        return lg != null && lg.noInteract.get() && blocksBreaking(pos);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    private void onStartBreaking(StartBreakingBlockEvent event) {
        if (blocksBreaking(event.blockPos)) event.cancel();
    }

    // ---------------------------------------------------------------- render / HUD

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (!render.get() || mc.player == null || lifted()) return;
        BlockPos o = origin();
        Direction d = direction();
        int bottom = LayerGuard.floorY(mc) + yOffset.get();
        if (mode.get() == Mode.Locked && !followHeight.get() && start != null) bottom = startFloor + yOffset.get();
        Direction right = d.getClockWise();
        int w = width.get(), lo = -(w - 1) / 2, hi = lo + w - 1;

        // Draw from where you are now (or the line's start, whichever is further along) up to render-length ahead.
        BlockPos feet = mc.player.blockPosition();
        int you = (feet.getX() - o.getX()) * d.getStepX() + (feet.getZ() - o.getZ()) * d.getStepZ();
        boolean both = mode.get() == Mode.Locked && behind.get();
        int from = both ? you - renderLength.get() : Math.max(0, you);
        int to = you + renderLength.get();
        if (to < from) return;

        BlockPos a = o.relative(d, from).relative(right, lo);
        BlockPos b = o.relative(d, to).relative(right, hi);
        AABB box = new AABB(Math.min(a.getX(), b.getX()), bottom, Math.min(a.getZ(), b.getZ()),
            Math.max(a.getX(), b.getX()) + 1, bottom + height.get(), Math.max(a.getZ(), b.getZ()) + 1).deflate(0.003);
        event.renderer.box(box, color.get(), lineColor.get(), ShapeMode.Both, 0);
    }

    public List<StatusHud.Line> hudLines() {
        List<StatusHud.Line> out = new ArrayList<>();
        if (!isActive() || mc.player == null) return out;
        out.add(new StatusHud.Line("Line Guard: " + direction().getName() + (mode.get() == Mode.Locked ? " (locked)" : " (facing)")
            + (lifted() ? "  [bypass]" : ""), lifted() ? StatusHud.WARN : StatusHud.ON));
        return out;
    }

    @Override
    public String getInfoString() {
        return mc.player == null ? null : direction().getName();
    }
}
