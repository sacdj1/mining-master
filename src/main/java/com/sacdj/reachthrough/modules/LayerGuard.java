package com.sacdj.reachthrough.modules;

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
        .description("Show the floor and ceiling limits as faint planes around you. Hidden inside solid ground, so you only see them where you've dug down/up to the limit.")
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

    private final Setting<Boolean> gridLines = sgVisual.add(new BoolSetting.Builder()
        .name("grid-lines")
        .description("Also draw faint block grid lines on the planes.")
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
        meteordevelopment.meteorclient.renderer.Renderer3D r = event.depthRenderer != null ? event.depthRenderer : event.renderer;
        double px = net.minecraft.util.Mth.lerp(event.tickDelta, mc.player.xOld, mc.player.getX());
        double pz = net.minecraft.util.Mth.lerp(event.tickDelta, mc.player.zOld, mc.player.getZ());
        // Floor plane sits on top of the first protected layer; ceiling plane under the first protected layer.
        // Mine Area box faces sit up to 2x face-offset off a block surface and are drawn see-through on top of
        // whatever is behind them, so the floor goes just ABOVE every box face and the ceiling just BELOW them.
        double lift = Math.max(0.0035, MineArea.faceOffsetNow() * 2.5);
        if (low != null) plane(r, px, pz, low + lift, floorColor.get());
        if (high != null) plane(r, px, pz, high + 1 - lift, ceilingColor.get());
    }

    /** A plane of block cells around (px, pz), alpha fading out with distance so it has no hard edge. */
    private void plane(meteordevelopment.meteorclient.renderer.Renderer3D r, double px, double pz, double y, SettingColor base) {
        int rad = visualRadius.get();
        int cx = (int) Math.floor(px), cz = (int) Math.floor(pz);
        double max = rad + 0.5;
        for (int x = cx - rad; x <= cx + rad; x++) {
            for (int z = cz - rad; z <= cz + rad; z++) {
                meteordevelopment.meteorclient.utils.render.color.Color c1 = fade(base, px, pz, x, z, max), c2 = fade(base, px, pz, x + 1, z, max);
                meteordevelopment.meteorclient.utils.render.color.Color c3 = fade(base, px, pz, x + 1, z + 1, max), c4 = fade(base, px, pz, x, z + 1, max);
                if (c1.a + c2.a + c3.a + c4.a == 0) continue;
                r.quad(x, y, z, x + 1, y, z, x + 1, y, z + 1, x, y, z + 1, c1, c2, c3, c4);
                if (gridLines.get()) {
                    r.line(x, y, z, x + 1, y, z, line(c1), line(c2));
                    r.line(x, y, z, x, y, z + 1, line(c1), line(c4));
                }
            }
        }
    }

    private static meteordevelopment.meteorclient.utils.render.color.Color fade(SettingColor base, double px, double pz, double x, double z, double max) {
        double d = Math.sqrt((x - px) * (x - px) + (z - pz) * (z - pz));
        double k = Math.max(0, 1 - d / max);
        return new meteordevelopment.meteorclient.utils.render.color.Color(base.r, base.g, base.b, (int) (base.a * k * k));
    }

    private static meteordevelopment.meteorclient.utils.render.color.Color line(meteordevelopment.meteorclient.utils.render.color.Color c) {
        return new meteordevelopment.meteorclient.utils.render.color.Color(c.r, c.g, c.b, Math.min(255, c.a * 3));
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
        info("Max floor set to %d (the layer you're standing on): nothing above Y %d can be broken.", floor, floor + 1 + maxOffset.get());
    }

    private void setYToFloor() {
        if (mc.player == null || !com.sacdj.reachthrough.ActivationWatchdog.keysFree()) return;
        int floor = keyFloor();
        overrideLevel.set(floor);
        overrideY.set(true);
        info("Min floor (override Y) set to %d (the layer you're standing on).", floor);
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
