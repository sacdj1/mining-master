package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.Notices;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;

import meteordevelopment.meteorclient.settings.ColorSetting;

import com.sacdj.reachthrough.ReachThroughAddon;
import com.sacdj.reachthrough.hud.StatusHud;
import meteordevelopment.meteorclient.events.entity.player.StartBreakingBlockEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.KeybindSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;

/**
 * Keeps your mining within a band of layers: nothing below the floor limit (the layer you're standing on)
 * and, optionally, nothing above the ceiling limit (above your head). Each limit can be lifted by looking
 * (almost) straight down / up, and the bypass key lifts everything while held. Optionally stops all
 * right-click interaction with blocks. Applies to manual mining, PacketMine and other mining modules alike.
 */
@Works(Works.Where.Anywhere)
@PlotSwitch(PlotSwitch.Mode.On)
public class LayerGuard extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgAbove = settings.createGroup("Above");
    private final SettingGroup sgArea = settings.createGroup("Mine Area Floors");

    public enum AreaFloors { Off, Limit, Replace }

    private final Setting<AreaFloors> areaFloors = sgArea.add(new EnumSetting.Builder<AreaFloors>()
        .name("mine-area-floors")
        .description("Use the floor/ceiling of the Mine Area boxes you're standing over (lowest and highest Y of the boxes around your column). "
            + "Limit = they add to the normal limits (never dig below the area's bottom or above its top). Replace = while over an area, its bottom and top are your only floor and ceiling. Off = ignore Mine Area.")
        .defaultValue(AreaFloors.Limit)
        .build()
    );

    // Floor (below you)

    private final Setting<Integer> minOffset = sgGeneral.add(new IntSetting.Builder()
        .name("lowest-layer")
        .description("Lowest layer you may break, relative to your feet. 0 = your feet level and up (the floor under you is protected). -1 = also the block you stand on.")
        .defaultValue(0)
        .range(-5, 5)
        .sliderRange(-2, 2)
        .build()
    );

    private final Setting<Boolean> overrideY = sgGeneral.add(new BoolSetting.Builder()
        .name("override-y")
        .description("Also allow mining down to a fixed Y level (e.g. the first layer). It only ever opens up more: when you stand below it, the normal lowest-layer rule applies, so it never blocks everything.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Integer> overrideLevel = sgGeneral.add(new IntSetting.Builder()
        .name("y-level")
        .description("Lowest Y you may break while override-y is on. Blocks at this Y and above are allowed.")
        .defaultValue(64)
        .range(-64, 320)
        .sliderRange(-64, 320)
        .visible(overrideY::get)
        .build()
    );

    private final Setting<Keybind> bypassKey = sgGeneral.add(new KeybindSetting.Builder()
        .name("bypass-key")
        .description("Hold to switch Layer Guard off for as long as the key is held (floor, ceiling and interacting).")
        .defaultValue(Keybind.none())
        .build()
    );

    private final Setting<Boolean> lookDownOff = sgGeneral.add(new BoolSetting.Builder()
        .name("auto-off-looking-down")
        .description("Lift the floor limit while you look (almost) straight down, so you can dig down on purpose.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Double> lookDownAngle = sgGeneral.add(new DoubleSetting.Builder()
        .name("look-down-angle")
        .description("How far down you must look to lift the floor limit, in degrees (90 = straight down).")
        .defaultValue(80)
        .range(30, 90)
        .sliderRange(45, 90)
        .decimalPlaces(0)
        .visible(lookDownOff::get)
        .build()
    );

    private final Setting<Integer> downDepth = sgGeneral.add(new IntSetting.Builder()
        .name("look-down-depth")
        .description("While looking down, how many layers below you open up. 1 = only the block you stand on: it pauses until you drop onto the next layer, then opens the next one. 0 = no limit.")
        .defaultValue(1)
        .range(0, 10)
        .sliderRange(0, 5)
        .visible(lookDownOff::get)
        .build()
    );

    private final Setting<Keybind> setYKey = sgGeneral.add(new KeybindSetting.Builder()
        .name("set-y-to-floor")
        .description("Press to turn on override-y and set y-level to the block you're standing on.")
        .defaultValue(Keybind.none())
        .action(this::setYToFloor)
        .build()
    );

    private final Setting<Boolean> noInteract = sgGeneral.add(new BoolSetting.Builder()
        .name("no-interact")
        .description("Optional: block all right-click interaction with blocks (doors, chests, buttons, placing...). Only the bypass key lifts this.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> noSwingOnGuarded = sgGeneral.add(new BoolSetting.Builder()
        .name("block-left-click")
        .description("Left-clicking a guarded block does nothing at all, not even the arm swing. For servers/plots that mine on left-click instead of the normal break.")
        .defaultValue(true)
        .build()
    );

    // Ceiling (above you)

    private final Setting<Boolean> protectAbove = sgAbove.add(new BoolSetting.Builder()
        .name("protect-above")
        .description("Don't let you break blocks above your head (unless you hold the bypass key or look straight up).")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> maxOffset = sgAbove.add(new IntSetting.Builder()
        .name("highest-layer")
        .description("Highest layer you may break, relative to your feet. 1 = up to your head level (the block above your head is protected). 2 = one more.")
        .defaultValue(1)
        .range(0, 6)
        .sliderRange(0, 4)
        .visible(protectAbove::get)
        .build()
    );

    private final Setting<Boolean> maxFloorOn = sgAbove.add(new BoolSetting.Builder()
        .name("max-floor")
        .description("Fixed highest floor: never break above head height of someone standing on this layer, wherever you are.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Integer> maxFloorY = sgAbove.add(new IntSetting.Builder()
        .name("max-floor-y")
        .description("Y of the highest floor (the block you'd stand on). Set it with set-max-floor.")
        .defaultValue(64)
        .range(-64, 320)
        .sliderRange(-64, 320)
        .visible(maxFloorOn::get)
        .build()
    );

    private final Setting<Keybind> setMaxFloor = sgAbove.add(new KeybindSetting.Builder()
        .name("set-max-floor")
        .description("Set max-floor-y to the layer you're standing on (and turn max-floor on).")
        .defaultValue(Keybind.none())
        .action(this::setMaxFloorHere)
        .build()
    );

    private final Setting<Boolean> lookUpOff = sgAbove.add(new BoolSetting.Builder()
        .name("auto-off-looking-up")
        .description("Lift the ceiling limit while you look (almost) straight up, so you can clear above you on purpose.")
        .defaultValue(true)
        .visible(protectAbove::get)
        .build()
    );

    private final Setting<Double> lookUpAngle = sgAbove.add(new DoubleSetting.Builder()
        .name("look-up-angle")
        .description("How far up you must look to lift the ceiling limit, in degrees (90 = straight up).")
        .defaultValue(80)
        .range(30, 90)
        .sliderRange(45, 90)
        .decimalPlaces(0)
        .visible(() -> protectAbove.get() && lookUpOff.get())
        .build()
    );

    private final Setting<Boolean> floorAtFreecam = sgGeneral.add(new BoolSetting.Builder()
        .name("floor-at-freecam")
        .description("While Freecam is on, set-y-to-floor and set-max-floor use the layer under the freecam camera (as if you stood where the camera is) instead of where your player stands.")
        .defaultValue(true)
        .build()
    );

    /** The floor the set-floor keys use: under the freecam camera (floor-at-freecam), else under your player. */
    private int keyFloor() {
        if (floorAtFreecam.get()) {
            Modules modules = Modules.get();
            meteordevelopment.meteorclient.systems.modules.render.Freecam fc = modules == null ? null
                : modules.get(meteordevelopment.meteorclient.systems.modules.render.Freecam.class);
            if (fc != null && fc.isActive()) return (int) Math.floor(fc.getY(1f)) - 1;
        }
        return floorY(mc);
    }

    // Visualiser

    private final SettingGroup sgVisual = settings.createGroup("Visualiser");

    public enum ShowWhen { Always, WhileMining }

    private final Setting<Boolean> visualise = sgVisual.add(new BoolSetting.Builder()
        .name("visualise")
        .description("Show the floor and ceiling limits around you (see style). Hidden inside solid ground unless through-walls is on.")
        .defaultValue(true)
        .build()
    );

    private final Setting<ShowWhen> showWhen = sgVisual.add(new EnumSetting.Builder<ShowWhen>()
        .name("show")
        .description("Always, or only while mining (break button held, or a few seconds after).")
        .defaultValue(ShowWhen.Always)
        .visible(visualise::get)
        .build()
    );

    private final Setting<Integer> visualRadius = sgVisual.add(new IntSetting.Builder()
        .name("radius")
        .description("How many blocks around you the planes reach (they fade out toward the edge).")
        .defaultValue(4)
        .range(1, 16)
        .sliderRange(1, 10)
        .visible(visualise::get)
        .build()
    );

    private final Setting<SettingColor> floorColor = sgVisual.add(new ColorSetting.Builder()
        .name("floor-color")
        .description("Floor limit: nothing below this gets broken.")
        .defaultValue(new SettingColor(255, 127, 0, 100))
        .visible(visualise::get)
        .build()
    );

    private final Setting<SettingColor> ceilingColor = sgVisual.add(new ColorSetting.Builder()
        .name("ceiling-color")
        .description("Ceiling limit: nothing above this gets broken.")
        .defaultValue(new SettingColor(255, 143, 0, 100))
        .visible(visualise::get)
        .build()
    );

    public enum VisualStyle { Fade, Solid, Grid, Outline, Blocks }
    public enum VisualShape { Square, Circle }

    private final Setting<VisualStyle> style = sgVisual.add(new EnumSetting.Builder<VisualStyle>()
        .name("style")
        .description("Fade: a plane that fades out toward the edge. Solid: an even plane with a hard edge. Grid: only block grid lines. "
            + "Outline: only a line around the edge of the area. Blocks: marks the protected blocks themselves, only where you've dug down/up to them.")
        .defaultValue(VisualStyle.Fade)
        .visible(visualise::get)
        .build()
    );

    private final Setting<VisualShape> shape = sgVisual.add(new EnumSetting.Builder<VisualShape>()
        .name("shape")
        .description("A square or a circle around you.")
        .defaultValue(VisualShape.Square)
        .visible(visualise::get)
        .build()
    );

    private final Setting<Boolean> showFloor = sgVisual.add(new BoolSetting.Builder()
        .name("show-floor")
        .defaultValue(true)
        .visible(visualise::get)
        .build()
    );

    private final Setting<Boolean> showCeiling = sgVisual.add(new BoolSetting.Builder()
        .name("show-ceiling")
        .defaultValue(true)
        .visible(visualise::get)
        .build()
    );

    private final Setting<Integer> nearDistance = sgVisual.add(new IntSetting.Builder()
        .name("only-when-near")
        .description("Only show the floor when your feet are this many blocks above it or closer (the ceiling: your head below it). 0 = always.")
        .defaultValue(0)
        .range(0, 64)
        .sliderRange(0, 16)
        .visible(visualise::get)
        .build()
    );

    private final Setting<Boolean> onlyDug = sgVisual.add(new BoolSetting.Builder()
        .name("only-dug-cells")
        .description("Only draw over cells where the protected layer is uncovered (air on your side of it), not inside solid ground. Blocks style always does this.")
        .defaultValue(false)
        .visible(() -> visualise.get() && style.get() != VisualStyle.Blocks && style.get() != VisualStyle.Outline)
        .build()
    );

    private final Setting<Boolean> throughWalls = sgVisual.add(new BoolSetting.Builder()
        .name("through-walls")
        .description("Draw on top of blocks instead of being hidden behind them.")
        .defaultValue(false)
        .visible(() -> !com.sacdj.reachthrough.NoEsp.forced() && visualise.get())
        .build()
    );

    private final Setting<Boolean> gridLines = sgVisual.add(new BoolSetting.Builder()
        .name("grid-lines")
        .description("Also draw block grid lines on the planes (Fade and Solid).")
        .defaultValue(false)
        .visible(() -> visualise.get() && (style.get() == VisualStyle.Fade || style.get() == VisualStyle.Solid))
        .build()
    );

    private final Setting<Integer> lineAlpha = sgVisual.add(new IntSetting.Builder()
        .name("line-opacity")
        .description("How solid the lines are (grid, outline, block edges), in the floor/ceiling colour.")
        .defaultValue(200)
        .range(0, 255)
        .sliderRange(0, 255)
        .visible(visualise::get)
        .build()
    );

    private final Setting<Double> lineThickness = sgVisual.add(new DoubleSetting.Builder()
        .name("line-thickness")
        .description("Line thickness in blocks (0.0625 = one texture pixel), drawn as flat strips on the plane. 0 = the normal thin 1-pixel lines.")
        .defaultValue(0.05)
        .range(0, 0.25)
        .sliderRange(0, 0.15)
        .decimalPlaces(3)
        .visible(visualise::get)
        .build()
    );

    private final Setting<Boolean> pulse = sgVisual.add(new BoolSetting.Builder()
        .name("pulse")
        .description("Gently pulse the brightness so it's easier to notice.")
        .defaultValue(false)
        .visible(visualise::get)
        .build()
    );

    private long miningSeen;

    @meteordevelopment.orbit.EventHandler
    private void onVisualise(meteordevelopment.meteorclient.events.render.Render3DEvent event) {
        if (!visualise.get() || mc.player == null || mc.level == null) return;
        long now = System.currentTimeMillis();
        if (mc.options.keyAttack.isDown()) miningSeen = now;
        if (showWhen.get() == ShowWhen.WhileMining && now - miningSeen > 3000) return;

        Integer low = lowestAllowedY(), high = highestAllowedY();
        meteordevelopment.meteorclient.renderer.Renderer3D r = throughWalls.get() && !com.sacdj.reachthrough.NoEsp.forced() || event.depthRenderer == null ? event.renderer : event.depthRenderer;
        double px = net.minecraft.util.Mth.lerp(event.tickDelta, mc.player.xOld, mc.player.getX());
        double py = net.minecraft.util.Mth.lerp(event.tickDelta, mc.player.yOld, mc.player.getY());
        double pz = net.minecraft.util.Mth.lerp(event.tickDelta, mc.player.zOld, mc.player.getZ());
        float pulseK = pulse.get() ? (float) (0.65 + 0.35 * Math.sin(now / 300.0)) : 1f;
        int near = nearDistance.get();
        // Floor plane sits on top of the first protected layer; ceiling plane under the first protected layer.
        // Mine Area box faces sit up to 2x face-offset off a block surface and are drawn see-through on top of
        // whatever is behind them, so the floor goes just ABOVE every box face and the ceiling just BELOW them.
        double lift = Math.max(0.0035, MineArea.faceOffsetNow() * 2.5);
        if (low != null && showFloor.get() && (near == 0 || py - low <= near))
            layer(r, px, pz, low + lift, low - 1, low, floorColor.get(), pulseK);
        if (high != null && showCeiling.get() && (near == 0 || high + 1 - (py + mc.player.getEyeHeight()) <= near))
            layer(r, px, pz, high + 1 - lift, high + 1, high, ceilingColor.get(), pulseK);
    }

    /**
     * One limit around (px, pz): the plane at height y, protecting blocks at layer protectedY, with openY the
     * layer on your side of it (air there = the limit is uncovered).
     */
    private void layer(meteordevelopment.meteorclient.renderer.Renderer3D r, double px, double pz, double y, int protectedY, int openY,
                       SettingColor base, float pulseK) {
        int rad = visualRadius.get();
        double max = rad + 0.5;
        boolean circle = shape.get() == VisualShape.Circle;
        VisualStyle st = style.get();
        meteordevelopment.meteorclient.utils.render.color.Color fill = scaled(base, base.a * pulseK);
        meteordevelopment.meteorclient.utils.render.color.Color edge = scaled(base, lineAlpha.get() * pulseK);

        if (st == VisualStyle.Outline) {
            outline(r, px, pz, y, max, circle, edge);
            return;
        }
        int cx = (int) Math.floor(px), cz = (int) Math.floor(pz);
        net.minecraft.core.BlockPos.MutableBlockPos pos = new net.minecraft.core.BlockPos.MutableBlockPos();
        for (int x = cx - rad; x <= cx + rad; x++) {
            for (int z = cz - rad; z <= cz + rad; z++) {
                if (circle && dist(px, pz, x + 0.5, z + 0.5) > max) continue;
                boolean needOpen = st == VisualStyle.Blocks || onlyDug.get();
                if (needOpen) {
                    if (!mc.level.getBlockState(pos.set(x, openY, z)).getCollisionShape(mc.level, pos).isEmpty()) continue;
                    if (st == VisualStyle.Blocks && mc.level.getBlockState(pos.set(x, protectedY, z)).isAir()) continue;
                }
                switch (st) {
                    case Fade -> {
                        var c1 = fade(fill, px, pz, x, z, max); var c2 = fade(fill, px, pz, x + 1, z, max);
                        var c3 = fade(fill, px, pz, x + 1, z + 1, max); var c4 = fade(fill, px, pz, x, z + 1, max);
                        if (c1.a + c2.a + c3.a + c4.a == 0) continue;
                        r.quad(x, y, z, x + 1, y, z, x + 1, y, z + 1, x, y, z + 1, c1, c2, c3, c4);
                        if (gridLines.get()) {
                            flat(r, x, y, z, x + 1, y, z, fade(edge, px, pz, x, z, max), fade(edge, px, pz, x + 1, z, max));
                            flat(r, x, y, z, x, y, z + 1, fade(edge, px, pz, x, z, max), fade(edge, px, pz, x, z + 1, max));
                        }
                    }
                    case Solid -> {
                        r.quad(x, y, z, x + 1, y, z, x + 1, y, z + 1, x, y, z + 1, fill);
                        if (gridLines.get()) {
                            flat(r, x, y, z, x + 1, y, z, edge);
                            flat(r, x, y, z, x, y, z + 1, edge);
                        }
                    }
                    case Grid -> {
                        flat(r, x, y, z, x + 1, y, z, fade(edge, px, pz, x, z, max), fade(edge, px, pz, x + 1, z, max));
                        flat(r, x, y, z, x, y, z + 1, fade(edge, px, pz, x, z, max), fade(edge, px, pz, x, z + 1, max));
                    }
                    case Blocks -> {
                        r.quad(x, y, z, x + 1, y, z, x + 1, y, z + 1, x, y, z + 1, fill);
                        flat(r, x, y, z, x + 1, y, z, edge);
                        flat(r, x + 1, y, z, x + 1, y, z + 1, edge);
                        flat(r, x + 1, y, z + 1, x, y, z + 1, edge);
                        flat(r, x, y, z + 1, x, y, z, edge);
                    }
                    default -> {}
                }
            }
        }
    }

    private void outline(meteordevelopment.meteorclient.renderer.Renderer3D r, double px, double pz, double y, double max, boolean circle,
                         meteordevelopment.meteorclient.utils.render.color.Color c) {
        if (circle) {
            int n = 48;
            for (int i = 0; i < n; i++) {
                double a1 = Math.PI * 2 * i / n, a2 = Math.PI * 2 * (i + 1) / n;
                flat(r, px + Math.cos(a1) * max, y, pz + Math.sin(a1) * max, px + Math.cos(a2) * max, y, pz + Math.sin(a2) * max, c);
            }
            return;
        }
        int rad = visualRadius.get();
        int cx = (int) Math.floor(px), cz = (int) Math.floor(pz);
        double x1 = cx - rad, x2 = cx + rad + 1, z1 = cz - rad, z2 = cz + rad + 1;
        flat(r, x1, y, z1, x2, y, z1, c);
        flat(r, x2, y, z1, x2, y, z2, c);
        flat(r, x2, y, z2, x1, y, z2, c);
        flat(r, x1, y, z2, x1, y, z1, c);
    }

    /** A line on the horizontal plane at y: a flat strip line-thickness wide (ends stretched so corners close), or a thin line. */
    private void flat(meteordevelopment.meteorclient.renderer.Renderer3D r, double x1, double y1, double z1, double x2, double y2, double z2,
                      meteordevelopment.meteorclient.utils.render.color.Color c1, meteordevelopment.meteorclient.utils.render.color.Color c2) {
        double h = lineThickness.get() / 2;
        if (h <= 0) {
            r.line(x1, y1, z1, x2, y2, z2, c1, c2);
            return;
        }
        double dx = x2 - x1, dz = z2 - z1, len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1e-9) return;
        double ux = dx / len * h, uz = dz / len * h; // along the line, half thickness
        double nx = -uz, nz = ux;                    // across it
        double ax = x1 - ux, az = z1 - uz, bx = x2 + ux, bz = z2 + uz;
        // a hair toward your eyes, so the strip doesn't flicker against the plane it lies on
        double off = mc.player != null && mc.player.getEyeY() < y1 ? -0.002 : 0.002;
        y1 += off;
        y2 += off;
        r.quad(ax + nx, y1, az + nz, bx + nx, y2, bz + nz, bx - nx, y2, bz - nz, ax - nx, y1, az - nz, c1, c2, c2, c1);
    }

    private void flat(meteordevelopment.meteorclient.renderer.Renderer3D r, double x1, double y1, double z1, double x2, double y2, double z2,
                      meteordevelopment.meteorclient.utils.render.color.Color c) {
        flat(r, x1, y1, z1, x2, y2, z2, c, c);
    }

    private static double dist(double ax, double az, double bx, double bz) {
        return Math.sqrt((ax - bx) * (ax - bx) + (az - bz) * (az - bz));
    }

    private static meteordevelopment.meteorclient.utils.render.color.Color scaled(SettingColor base, double alpha) {
        return new meteordevelopment.meteorclient.utils.render.color.Color(base.r, base.g, base.b, (int) Math.max(0, Math.min(255, alpha)));
    }

    private static meteordevelopment.meteorclient.utils.render.color.Color fade(meteordevelopment.meteorclient.utils.render.color.Color base,
                                                                                 double px, double pz, double x, double z, double max) {
        double k = Math.max(0, 1 - dist(x, z, px, pz) / max);
        return new meteordevelopment.meteorclient.utils.render.color.Color(base.r, base.g, base.b, (int) (base.a * k * k));
    }

    public LayerGuard() {
        super(ReachThroughAddon.CATEGORY, "layer-guard",
            "Keep mining between your floor and ceiling layers, with no block interaction.");
        // Default toggle key: B (a key you set yourself in the module still wins, it is loaded after this).
        keybind.set(meteordevelopment.meteorclient.utils.misc.Keybind.fromKey(com.mojang.blaze3d.platform.InputConstants.KEY_B));
    }

    // State

    private boolean bypassHeld() {
        return bypassKey.get().isSet() && bypassKey.get().isPressed() && com.sacdj.reachthrough.ActivationWatchdog.keysFree();
    }

    /** On and not bypassed with the key. */
    private boolean on() {
        return isActive() && !bypassHeld();
    }

    // getXRot(): +90 = straight down, -90 = straight up. The small margin lets a "full" 90 still trigger.
    private boolean lookingDown() {
        return lookDownOff.get() && mc.player != null && viewPitch() >= lookDownAngle.get() - 0.5;
    }

    private boolean lookingUp() {
        return lookUpOff.get() && mc.player != null && viewPitch() <= -(lookUpAngle.get() - 0.5);
    }

    private float viewPitch() {
        return mc.player.getXRot();
    }

    private boolean floorOn() {
        return on() && !lookingDown();
    }

    private boolean ceilingOn() {
        return on() && protectAbove.get() && !lookingUp();
    }

    private static LayerGuard instance() {
        Modules modules = Modules.get();
        return modules == null ? null : modules.get(LayerGuard.class);
    }

    /**
     * Y of the block you're standing on. Uses your exact height instead of your block position, so
     * standing on shorter blocks (dirt path, farmland, mud, soul sand, snow layers) doesn't count one too low.
     */
    public static int floorY(Minecraft mc) {
        return (int) Math.floor(mc.player.getY() - 0.001);
    }

    /** Y of your feet layer: one above the block you stand on. */
    public static int feetY(Minecraft mc) {
        return floorY(mc) + 1;
    }

    /** Your override y-level, or null if the floor limit or override-y is off. */
    /** True while Layer Guard is on but currently lifted: bypass key held, or looking past the down/up angle. */
    public static boolean lifted() {
        LayerGuard lg = instance();
        return lg != null && lg.isActive() && (lg.bypassHeld() || lg.lookingDown() || lg.lookingUp());
    }

    public static Integer overrideLayer() {
        LayerGuard lg = instance();
        if (lg == null || !lg.floorOn() || !lg.overrideY.get()) return null;
        return lg.overrideLevel.get();
    }

    /** Lowest Y you may break right now, or null if the floor limit is off. */
    public static Integer lowestAllowedY() {
        LayerGuard lg = instance();
        Minecraft mc = Minecraft.getInstance();
        if (lg == null || mc.player == null || !lg.on()) return null;
        // Remember the layer you last stood on, so falling through a hole doesn't open the next layer early.
        if (mc.player.onGround() || lg.groundFloor == null) lg.groundFloor = floorY(mc);
        int[] area = lg.area(mc);
        if (lg.lookingDown()) {
            int depth = lg.downDepth.get();
            if (depth <= 0) return null;
            int low = lg.groundFloor - depth + 1;
            return area != null && lg.areaFloors.get() != AreaFloors.Off ? Math.max(low, area[0]) : low;
        }
        int base = lg.lowestY(feetY(mc));
        if (area == null) return base;
        return lg.areaFloors.get() == AreaFloors.Replace ? area[0] : Math.max(base, area[0]);
    }

    private Integer groundFloor;

    /** {lowest Y, highest Y} of the Mine Area boxes around your column, or null if off / not over an area. */
    private int[] area(Minecraft mc) {
        if (areaFloors.get() == AreaFloors.Off || mc.player == null) return null;
        return MineArea.floorsAt(mc.player.blockPosition());
    }

    /** Highest Y you may break right now, or null if the ceiling limit is off. */
    public static Integer highestAllowedY() {
        LayerGuard lg = instance();
        Minecraft mc = Minecraft.getInstance();
        if (lg == null || !lg.on() || lg.lookingUp() || mc.player == null) return null;
        Integer base = lg.protectAbove.get() ? feetY(mc) + lg.maxOffset.get() : null;
        if (lg.maxFloorOn.get()) {
            int cap = lg.maxFloorY.get() + 1 + lg.maxOffset.get();
            base = base == null ? cap : Math.min(base, cap);
        }
        int[] area = lg.area(mc);
        if (area == null) return base;
        if (lg.areaFloors.get() == AreaFloors.Replace || base == null) return area[1];
        return Math.min(base, area[1]);
    }

    /** True if Layer Guard says this block may not be broken right now (below the floor or above the ceiling). */
    public static boolean blocksBreaking(BlockPos pos) {
        if (FallPreventer.blocks(pos)) return true;
        Integer low = lowestAllowedY();
        if (low != null && pos.getY() < low) return true;
        Integer high = highestAllowedY();
        return high != null && pos.getY() > high;
    }

    /** True if left-clicks on this block should be swallowed entirely (no swing). */
    public static boolean blocksLeftClick(BlockPos pos) {
        LayerGuard lg = instance();
        return lg != null && lg.noSwingOnGuarded.get() && blocksBreaking(pos);
    }

    /** True if Layer Guard is on and block interaction is disabled. */
    public static boolean blocksInteract() {
        LayerGuard lg = instance();
        return lg != null && lg.on() && lg.noInteract.get();
    }

    /** Lowest breakable Y: the fixed override level, or relative to your feet. */
    private int lowestY(int feetY) {
        int relative = feetY + minOffset.get();
        return overrideY.get() ? Math.min(relative, overrideLevel.get()) : relative;
    }

    private void setMaxFloorHere() {
        if (mc.player == null || !com.sacdj.reachthrough.ActivationWatchdog.keysFree()) return;
        int floor = keyFloor();
        maxFloorY.set(floor);
        maxFloorOn.set(true);
        Notices.info(this, "Max floor set to %d (the layer you're standing on): nothing above Y %d can be broken.", floor, floor + 1 + maxOffset.get());
    }

    private void setYToFloor() {
        if (mc.player == null || !com.sacdj.reachthrough.ActivationWatchdog.keysFree()) return;
        int floor = keyFloor();
        overrideLevel.set(floor);
        overrideY.set(true);
        Notices.info(this, "Min floor (override Y) set to %d (the layer you're standing on).", floor);
    }

    @Override
    public String getInfoString() {
        if (mc.player == null) return null;
        if (bypassHeld()) return "BYPASS";
        Integer low = lowestAllowedY(), high = highestAllowedY();
        String floor = low == null ? "down open" : (lookingDown() ? "down to Y " : "Y ") + low;
        if (high == null) return floor + (lookingUp() ? " | up open" : "");
        return floor + " | max " + high;
    }

    /** Lines for the Layer Guard HUD element. */
    public List<StatusHud.Line> hudLines() {
        List<StatusHud.Line> out = new ArrayList<>();
        if (!isActive()) {
            out.add(new StatusHud.Line("Layer Guard: off", StatusHud.OFF));
            return out;
        }
        if (mc.player == null) {
            out.add(new StatusHud.Line("Layer Guard: on", StatusHud.ON));
            return out;
        }
        if (bypassHeld()) {
            out.add(new StatusHud.Line("Layer Guard: BYPASS (key held)", StatusHud.ALERT));
            return out;
        }
        out.add(new StatusHud.Line("Layer Guard: on", StatusHud.ON));

        int[] area = area(mc);
        Integer low = lowestAllowedY(), high = highestAllowedY();
        if (lookingDown() && low == null) out.add(new StatusHud.Line("Floor: OFF (looking down)", StatusHud.WARN));
        else if (lookingDown()) out.add(new StatusHud.Line("Floor: looking down - can dig to Y " + low, StatusHud.WARN));
        else if (low != null) {
            String why = area != null && low == area[0] ? " (mine area)" : (overrideY.get() && overrideLevel.get() < feetY(mc) + minOffset.get() ? " (override)" : "");
            out.add(new StatusHud.Line("Floor: lowest Y " + low + why, StatusHud.INFO));
        }

        if (lookingUp()) out.add(new StatusHud.Line("Ceiling: OFF (looking up)", StatusHud.WARN));
        else if (high == null) out.add(new StatusHud.Line("Ceiling: not protected", StatusHud.OFF));
        else out.add(new StatusHud.Line("Ceiling: highest Y " + high + (area != null && high == area[1] ? " (mine area)" : ""), StatusHud.INFO));

        if (noInteract.get()) out.add(new StatusHud.Line("No interact", StatusHud.OFF));
        return out;
    }

    // Runs before PacketMine and other modules; a cancelled event isn't passed on to them.
    @EventHandler(priority = EventPriority.HIGHEST)
    private void onStartBreaking(StartBreakingBlockEvent event) {
        if (blocksBreaking(event.blockPos)) event.cancel();
    }
}
