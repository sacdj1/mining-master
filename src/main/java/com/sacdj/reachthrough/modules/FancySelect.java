package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.ReachThroughAddon;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.renderer.Renderer3D;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.ColorListSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;

/**
 * Fancy Selection: Asteroid's block-selection outline, but with smooth colour gradients (same colour math as
 * SSBU's Block Highlight: colour cycle, RGB, per-corner gradients) and an optional glide between blocks.
 * Replaces the vanilla outline while it's on.
 */
@Works(Works.Where.Anywhere)
public class FancySelect extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgColor = settings.createGroup("Colours");

    public enum Style { Gradient, ColorCycle, Rgb }
    public enum Direction3 { Diagonal, Vertical, Horizontal, Around }

    // General

    private final Setting<ShapeMode> shapeMode = sgGeneral.add(new EnumSetting.Builder<ShapeMode>()
        .name("shape-mode")
        .description("Lines, Sides (filled faces) or Both.")
        .defaultValue(ShapeMode.Both)
        .build()
    );

    private final Setting<Boolean> advanced = sgGeneral.add(new BoolSetting.Builder()
        .name("advanced")
        .description("Follow the block's real shape (every part of stairs, fences...) instead of one box around it.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> oneSide = sgGeneral.add(new BoolSetting.Builder()
        .name("one-side")
        .description("Only colour the face you're looking at.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> hideInside = sgGeneral.add(new BoolSetting.Builder()
        .name("hide-when-inside")
        .description("Don't draw it while your camera is inside the block.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> throughWalls = sgGeneral.add(new BoolSetting.Builder()
        .name("draw-on-top")
        .description("Draw over everything (like Asteroid's block-selection). Off = hidden behind other blocks, like the vanilla outline.")
        .defaultValue(true)
        .visible(() -> !com.sacdj.reachthrough.NoEsp.forced())
        .build()
    );

    private final Setting<Boolean> smooth = sgGeneral.add(new BoolSetting.Builder()
        .name("smooth-movement")
        .description("Glide from block to block instead of jumping.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Double> smoothSpeed = sgGeneral.add(new DoubleSetting.Builder()
        .name("glide-speed")
        .description("How quickly it catches up with the new block (per tick). 1 = instant.")
        .defaultValue(0.45)
        .range(0.05, 1)
        .sliderRange(0.1, 1)
        .visible(smooth::get)
        .build()
    );

    private final Setting<Double> grow = sgGeneral.add(new DoubleSetting.Builder()
        .name("expand")
        .description("Make the box this much bigger than the block on each side (stops flicker with the block surface).")
        .defaultValue(0.002)
        .range(0, 0.25)
        .sliderRange(0, 0.05)
        .decimalPlaces(3)
        .build()
    );

    private final Setting<Double> lineThickness = sgGeneral.add(new DoubleSetting.Builder()
        .name("line-thickness")
        .description("Line thickness in blocks (0.0625 = one texture pixel). 0 = the normal thin 1-pixel lines.")
        .defaultValue(0.02)
        .range(0, 0.25)
        .sliderRange(0, 0.1)
        .decimalPlaces(3)
        .visible(() -> shapeMode.get() != ShapeMode.Sides)
        .build()
    );

    // Colours

    private final Setting<Style> style = sgColor.add(new EnumSetting.Builder<Style>()
        .name("style")
        .description("Gradient = colours flow smoothly across the box, corner to corner. ColorCycle = the whole box fades through the colours. Rgb = rainbow flowing across the box.")
        .defaultValue(Style.Gradient)
        .build()
    );

    private final Setting<List<SettingColor>> colors = sgColor.add(new ColorListSetting.Builder()
        .name("colors")
        .description("Colours to blend between, in order (loops back to the first).")
        .defaultValue(new ArrayList<>(List.of(new SettingColor(255, 140, 40), new SettingColor(255, 60, 200), new SettingColor(60, 200, 255))))
        .visible(() -> style.get() != Style.Rgb)
        .build()
    );

    private final Setting<Direction3> direction = sgColor.add(new EnumSetting.Builder<Direction3>()
        .name("direction")
        .description("Which way the gradient runs: Diagonal (corner to corner), Vertical, Horizontal, or Around (circles around the box).")
        .defaultValue(Direction3.Diagonal)
        .visible(() -> style.get() != Style.ColorCycle)
        .build()
    );

    private final Setting<Double> size = sgColor.add(new DoubleSetting.Builder()
        .name("gradient-size")
        .description("Blocks per colour step. 1 = one colour change across one block; smaller = more colours on the box.")
        .defaultValue(1)
        .range(0.1, 16)
        .sliderRange(0.25, 4)
        .visible(() -> style.get() != Style.ColorCycle)
        .build()
    );

    private final Setting<Double> speed = sgColor.add(new DoubleSetting.Builder()
        .name("speed")
        .description("How fast the colours move: colour steps per second (Gradient / ColorCycle) or rainbow turns per second (Rgb). 0 = still.")
        .defaultValue(0.6)
        .range(0, 10)
        .sliderRange(0, 3)
        .build()
    );

    private final Setting<Integer> sideAlpha = sgColor.add(new IntSetting.Builder()
        .name("side-alpha")
        .description("Transparency of the filled faces (0-255).")
        .defaultValue(45)
        .range(0, 255)
        .sliderRange(0, 255)
        .build()
    );

    private final Setting<Integer> lineAlpha = sgColor.add(new IntSetting.Builder()
        .name("line-alpha")
        .description("Transparency of the lines (0-255).")
        .defaultValue(255)
        .range(0, 255)
        .sliderRange(0, 255)
        .build()
    );

    public FancySelect() {
        super(ReachThroughAddon.CATEGORY, "fancy-selection",
            "The outline on the block you look at, with smooth animated colour gradients. Replaces the vanilla outline.");
    }

    /** True while this replaces the vanilla block outline. */
    public static boolean hidesVanilla() {
        Modules m = Modules.get();
        FancySelect gs = m == null ? null : m.get(FancySelect.class);
        return gs != null && gs.isActive();
    }

    // Smooth movement: the drawn origin glides toward the real block.
    private Vec3 shown;
    private BlockPos lastPos;
    private long lastFrame;

    @Override
    public void onActivate() {
        shown = null;
        lastPos = null;
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (mc.level == null || !(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
            shown = null;
            return;
        }
        BlockPos pos = hit.getBlockPos();
        BlockState state = mc.level.getBlockState(pos);
        VoxelShape shape = state.getShape(mc.level, pos);
        if (shape.isEmpty()) return;

        Vec3 cam = mc.gameRenderer.mainCamera().position();
        if (hideInside.get() && shape.bounds().move(pos).contains(cam)) return;

        // Glide: shift every box by (shown - pos), with shown easing toward pos each frame.
        long now = System.nanoTime();
        float ticks = lastFrame == 0 ? 1 : Math.min(5f, (now - lastFrame) / 50_000_000f);
        lastFrame = now;
        Vec3 target = Vec3.atLowerCornerOf(pos);
        if (!smooth.get() || shown == null || shown.distanceTo(target) > 8) shown = target;
        else shown = shown.lerp(target, 1 - Math.pow(1 - smoothSpeed.get(), ticks));
        lastPos = pos;
        Vec3 shift = shown.subtract(target);

        Renderer3D r = throughWalls.get() && !com.sacdj.reachthrough.NoEsp.forced() || event.depthRenderer == null ? event.renderer : event.depthRenderer;
        double t = now / 1e9;
        double g = grow.get();
        List<AABB> boxes = advanced.get() ? shape.toAabbs() : List.of(shape.bounds());
        for (AABB local : boxes) {
            AABB b = local.move(pos).move(shift).inflate(g);
            box(r, b, oneSide.get() ? hit.getDirection() : null, t);
        }
    }

    /** One box with a colour per corner, so colours run smoothly across faces and edges. */
    private void box(Renderer3D r, AABB b, Direction only, double t) {
        double[][] c = new double[8][];
        Color[] side = new Color[8], line = new Color[8];
        Vec3 center = b.getCenter();
        for (int k = 0; k < 8; k++) {
            c[k] = new double[] {(k & 4) != 0 ? b.maxX : b.minX, (k & 2) != 0 ? b.maxY : b.minY, (k & 1) != 0 ? b.maxZ : b.minZ};
            int[] rgb = colorAt(c[k][0], c[k][1], c[k][2], center, t);
            side[k] = new Color(rgb[0], rgb[1], rgb[2], sideAlpha.get());
            line[k] = new Color(rgb[0], rgb[1], rgb[2], lineAlpha.get());
        }
        // Faces as corner indices (bit 4 = x, 2 = y, 1 = z), with the direction each one faces.
        int[][] faces = {{0, 4, 5, 1}, {2, 3, 7, 6}, {0, 2, 6, 4}, {1, 5, 7, 3}, {0, 1, 3, 2}, {4, 6, 7, 5}};
        Direction[] dirs = {Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};

        if (shapeMode.get() != ShapeMode.Lines) {
            for (int f = 0; f < 6; f++) {
                if (only != null && dirs[f] != only) continue;
                int[] q = faces[f];
                r.quad(c[q[0]][0], c[q[0]][1], c[q[0]][2], c[q[1]][0], c[q[1]][1], c[q[1]][2],
                    c[q[2]][0], c[q[2]][1], c[q[2]][2], c[q[3]][0], c[q[3]][1], c[q[3]][2],
                    side[q[0]], side[q[1]], side[q[2]], side[q[3]]);
            }
        }
        if (shapeMode.get() != ShapeMode.Sides) {
            if (only != null) {
                // Just the outline of that one face.
                for (int f = 0; f < 6; f++) {
                    if (dirs[f] != only) continue;
                    int[] q = faces[f];
                    for (int e = 0; e < 4; e++) {
                        int a = q[e], z = q[(e + 1) % 4];
                        edge(r, c[a], c[z], line[a], line[z]);
                    }
                }
            } else {
                for (int k = 0; k < 8; k++) {
                    for (int bit = 1; bit <= 4; bit <<= 1) {
                        if ((k & bit) != 0) continue;
                        int o = k | bit;
                        edge(r, c[k], c[o], line[k], line[o]);
                    }
                }
            }
        }
    }

    /**
     * One edge. Thin: a normal line. Thick: a square bar around the edge (its colour still fades from end to end),
     * stretched by half the thickness at both ends so corners close up.
     */
    private void edge(Renderer3D r, double[] a, double[] b, Color ca, Color cb) {
        double h = lineThickness.get() / 2;
        if (h <= 0) {
            r.line(a[0], a[1], a[2], b[0], b[1], b[2], ca, cb);
            return;
        }
        int axis = a[0] != b[0] ? 0 : a[1] != b[1] ? 1 : 2;
        int o1 = axis == 0 ? 1 : 0, o2 = axis == 2 ? 1 : 2;
        double[] p = a.clone(), q = b.clone();
        double sign = Math.signum(q[axis] - p[axis]);
        p[axis] -= sign * h;
        q[axis] += sign * h;
        double[][] ring = {{-h, -h}, {h, -h}, {h, h}, {-h, h}};
        for (int i = 0; i < 4; i++) {
            double[] u = ring[i], v = ring[(i + 1) % 4];
            double[] p1 = p.clone(), q1 = q.clone(), q2 = q.clone(), p2 = p.clone();
            p1[o1] += u[0]; p1[o2] += u[1];
            q1[o1] += u[0]; q1[o2] += u[1];
            q2[o1] += v[0]; q2[o2] += v[1];
            p2[o1] += v[0]; p2[o2] += v[1];
            r.quad(p1[0], p1[1], p1[2], q1[0], q1[1], q1[2], q2[0], q2[1], q2[2], p2[0], p2[1], p2[2], ca, cb, cb, ca);
        }
    }

    /** RGB at a world point for the chosen style. */
    private int[] colorAt(double x, double y, double z, Vec3 center, double t) {
        double proj = switch (direction.get()) {
            case Diagonal -> x + y + z;
            case Vertical -> y;
            case Horizontal -> x + z;
            case Around -> (Math.atan2(z - center.z, x - center.x) / (2 * Math.PI) + 0.5) * 4 + (y - center.y);
        };
        double sz = size.get();
        switch (style.get()) {
            case Rgb -> {
                double hue = proj / sz / 6 - t * speed.get();
                int rgb = java.awt.Color.HSBtoRGB((float) (hue - Math.floor(hue)), 0.85f, 1f);
                return new int[] {(rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255};
            }
            case ColorCycle -> {
                return blend(t * speed.get());
            }
            default -> {
                return blend(proj / sz - t * speed.get());
            }
        }
    }

    private int[] blend(double pos) {
        List<SettingColor> cols = colors.get();
        if (cols.isEmpty()) return new int[] {255, 255, 255};
        int n = cols.size();
        double p = ((pos % n) + n) % n;
        int i = (int) Math.floor(p);
        double f = p - i;
        Color a = cols.get(i % n), b = cols.get((i + 1) % n);
        return new int[] {(int) (a.r + (b.r - a.r) * f), (int) (a.g + (b.g - a.g) * f), (int) (a.b + (b.b - a.b) * f)};
    }
}
