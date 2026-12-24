package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.Notices;
import meteordevelopment.meteorclient.utils.render.color.Color;
import com.mojang.blaze3d.platform.InputConstants;
import com.sacdj.reachthrough.ReachThroughAddon;
import com.sacdj.reachthrough.hud.StatusHud;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.WindowScreen;
import meteordevelopment.meteorclient.gui.widgets.WWidget;
import meteordevelopment.meteorclient.gui.widgets.containers.WHorizontalList;
import meteordevelopment.meteorclient.gui.widgets.containers.WTable;
import meteordevelopment.meteorclient.gui.widgets.containers.WVerticalList;
import meteordevelopment.meteorclient.gui.widgets.input.WIntEdit;
import meteordevelopment.meteorclient.gui.widgets.input.WTextBox;
import meteordevelopment.meteorclient.gui.widgets.pressable.WButton;
import meteordevelopment.meteorclient.gui.widgets.pressable.WMinus;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.Systems;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.render.Freecam;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import net.minecraft.client.Camera;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3fc;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Where you're allowed to mine, as named AREAS, each made of as many boxes as it takes to cover the
 * shape (the layers of a pit that widens going down, an L-shaped tunnel, ...). Same idea as VL+'s
 * named areas: one area = a list of boxes, inside any box = inside the area.
 *
 * Keys:
 *   mark-key:     sets the next missing corner: finishes an unfinished box first, otherwise starts a
 *                 new box in the TARGET area (picked in the panel; defaults to the area you're in).
 *   remove-key:   deletes the single box you're aiming at (or standing in), not the whole area.
 *   new-area-key: (unbound by default) starts a new area and makes it the target.
 * Corners are moved in an area's Edit screen: type coordinates, or "Aim here" / "My pos".
 * "Here" = the block you aim at, or with Freecam on, the block the camera is in (corner-at-freecam).
 * Every change is written to disk immediately.
 */
@Works(Works.Where.Anywhere)
@PlotSwitch(PlotSwitch.Mode.On)
public class MineArea extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgRender = settings.createGroup("Render");

    private final Setting<Keybind> markKey = sgGeneral.add(new KeybindSetting.Builder()
        .name("mark-key")
        .description("Set the next missing corner: an unfinished box first, otherwise starts a new box in the target area.")
        .defaultValue(Keybind.fromKey(InputConstants.KEY_Y))
        .action(this::mark)
        .build()
    );

    private final Setting<Boolean> hudBoxes = sgGeneral.add(new BoolSetting.Builder()
        .name("hud-list-boxes")
        .description("The Mine Area HUD also lists every area with all its boxes. Off: just the box you're in (on the In: line).")
        .defaultValue(false)
        .build()
    );

    private final Setting<Keybind> removeKey = sgGeneral.add(new KeybindSetting.Builder()
        .name("remove-key")
        .description("Delete the box you're aiming at (or standing in). Only that box, not its whole area.")
        .defaultValue(Keybind.fromKey(InputConstants.KEY_U))
        .action(this::removeAimed)
        .build()
    );

    private final Setting<Keybind> newAreaKey = sgGeneral.add(new KeybindSetting.Builder()
        .name("new-area-key")
        .description("Start a new area and make it the target, so the next mark-key boxes go into it.")
        .defaultValue(Keybind.fromKey(com.mojang.blaze3d.platform.InputConstants.KEY_J))
        .action(this::newAreaFromKey)
        .build()
    );

    private final Setting<Boolean> freecamPosition = sgGeneral.add(new BoolSetting.Builder()
        .name("corner-at-freecam")
        .description("While Freecam is on, a corner is the block your freecam camera is inside, not the block you look at.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Double> aimRange = sgGeneral.add(new DoubleSetting.Builder()
        .name("aim-range")
        .description("How far away you can aim a corner.")
        .defaultValue(96)
        .range(4, 256)
        .sliderRange(8, 160)
        .build()
    );

    private final Setting<List<String>> areasSetting = sgGeneral.add(new StringListSetting.Builder()
        .name("areas")
        .description("Raw storage, one area per line. Use the panel instead.")
        // Ships with the Mining Masters mine: the dirt layers and the top.
        .defaultValue(new ArrayList<>(List.of(
            "Mine Area: #78FF78 | dirt = 5254015 199 5243514 5254063 185 5243476 | 5254074 139 5243465 5254004 84 5243525 | top = 5254015 200 5243514 5254063 201 5243476 | 5254011 140 5243472 5254067 184 5243518")))
        .visible(() -> false)
        .build()
    );

    /** Where the plot was (ServerInfo's plot shift) when the boxes were last moved: they follow it when it moves. */
    private final Setting<Integer> boxesShiftX = sgGeneral.add(new IntSetting.Builder()
        .name("boxes-plot-shift-x")
        .description("Internal: the plot shift the boxes are at.")
        .defaultValue(0)
        .range(-100000000, 100000000)
        .visible(() -> false)
        .build()
    );

    private final Setting<Integer> boxesShiftZ = sgGeneral.add(new IntSetting.Builder()
        .name("boxes-plot-shift-z")
        .description("Internal: the plot shift the boxes are at.")
        .defaultValue(0)
        .range(-100000000, 100000000)
        .visible(() -> false)
        .build()
    );

    /** Pre-areas storage (one box per line). Read once, migrated into areas, then emptied. */
    private final Setting<List<String>> legacyBoxes = sgGeneral.add(new StringListSetting.Builder()
        .name("boxes")
        .description("Old storage, migrated automatically.")
        .visible(() -> false)
        .build()
    );

    private final Setting<Boolean> render = sgRender.add(new BoolSetting.Builder()
        .name("render")
        .description("Draw the boxes.")
        .defaultValue(true)
        .build()
    );

    public final Setting<Boolean> alwaysRender = sgRender.add(new BoolSetting.Builder()
        .name("visualize-always")
        .description("Keep drawing the boxes even while Mine Area is turned off.")
        .defaultValue(true)
        .visible(render::get)
        .build()
    );

    private final Setting<Boolean> markerOnlyFreecam = sgRender.add(new BoolSetting.Builder()
        .name("corner-marker-only-in-freecam")
        .description("Only show the yellow 'here' corner marker (and the live preview of an unfinished box) while Freecam is on. The finished boxes are still drawn all the time.")
        .defaultValue(true)
        .visible(render::get)
        .build()
    );

    private final Setting<Boolean> boundingBox = sgRender.add(new BoolSetting.Builder()
        .name("display-as-bounding-box")
        .description("Draw boxes as solid see-through volumes (filled sides + edges) instead of just outlines.")
        .defaultValue(true)
        .visible(render::get)
        .build()
    );

    private final Setting<SettingColor> fillColor = sgRender.add(new ColorSetting.Builder()
        .name("fill-color")
        .description("Side colour when displaying as bounding box (its alpha is used with each area's own colour).")
        .defaultValue(new SettingColor(120, 255, 120, 35))
        .visible(() -> render.get() && boundingBox.get())
        .build()
    );

    private final Setting<Boolean> hideWalls = sgRender.add(new BoolSetting.Builder()
        .name("dont-show-walls")
        .description("Only draw each box's floor and ceiling, not its vertical sides.")
        .defaultValue(false)
        .visible(render::get)
        .build()
    );

    private final Setting<Boolean> smartFaces = sgRender.add(new BoolSetting.Builder()
        .name("smart-face-offset")
        .description("Nudge each filled face toward open air, block by block: no flicker against terrain, and a face never sinks into a block where you can't see it (e.g. a box top under the ground). Faces shared with another box get a different nudge, so boxes don't flicker against each other either.")
        .defaultValue(true)
        .visible(() -> render.get() && boundingBox.get())
        .build()
    );

    private final Setting<Double> faceOffset = sgRender.add(new DoubleSetting.Builder()
        .name("face-offset")
        .description("How far faces are nudged off the block surface. Raise it if you still see flicker from far away.")
        .defaultValue(0.005)
        .range(0.001, 0.05)
        .sliderRange(0.001, 0.02)
        .decimalPlaces(3)
        .visible(render::get)
        .build()
    );

    private final Setting<Boolean> noEsp = sgRender.add(new BoolSetting.Builder()
        .name("no-esp")
        .description("Don't draw through walls: boxes are hidden behind blocks like normal geometry.")
        .defaultValue(false)
        .visible(() -> !com.sacdj.reachthrough.NoEsp.forced() && render.get())
        .build()
    );

    private final Setting<Boolean> perAreaColors = sgRender.add(new BoolSetting.Builder()
        .name("per-area-colors")
        .description("Give every area its own colour automatically (change one with its colour button). Off = all areas use box-color unless they have their own.")
        .defaultValue(true)
        .visible(render::get)
        .build()
    );

    private final Setting<SettingColor> boxColor = sgRender.add(new ColorSetting.Builder()
        .name("box-color")
        .description("Outline colour (its alpha is used with each area's own colour).")
        .defaultValue(new SettingColor(120, 255, 120, 200))
        .visible(render::get)
        .build()
    );

    private final Setting<SettingColor> previewColor = sgRender.add(new ColorSetting.Builder()
        .name("preview-color")
        .description("Unfinished boxes and the block 'here' points at.")
        .defaultValue(new SettingColor(255, 230, 60, 230))
        .visible(render::get)
        .build()
    );

    private final Setting<SettingColor> aimedBoxColor = sgRender.add(new ColorSetting.Builder()
        .name("aimed-box-color")
        .description("Highlight for the box the remove key would delete (while the key is held).")
        .defaultValue(new SettingColor(255, 80, 80, 230))
        .visible(render::get)
        .build()
    );

    // ---------------------------------------------------------------- grid

    private final SettingGroup sgGrid = settings.createGroup("Grid");

    public enum GridFaces { All, TopAndBottom, Walls }

    private final Setting<Boolean> grid = sgGrid.add(new BoolSetting.Builder()
        .name("grid")
        .description("Draw block grid lines on a box's faces, only near you: faces within grid-radius of you, fading out with distance.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> gridOnly = sgGrid.add(new BoolSetting.Builder()
        .name("grid-only")
        .description("Show just the grid: no box outlines or faces. The grid also shows while Render (the boxes) is off.")
        .defaultValue(true)
        .visible(grid::get)
        .build()
    );

    private final Setting<Integer> gridRadius = sgGrid.add(new IntSetting.Builder()
        .name("grid-radius")
        .description("How close (blocks) you must be to a face for its grid to show, and how far around you it reaches.")
        .defaultValue(5)
        .range(1, 24)
        .sliderRange(1, 12)
        .visible(grid::get)
        .build()
    );

    private final Setting<GridFaces> gridFaces = sgGrid.add(new EnumSetting.Builder<GridFaces>()
        .name("grid-faces")
        .description("Which faces get a grid.")
        .defaultValue(GridFaces.All)
        .visible(grid::get)
        .build()
    );

    private final Setting<Boolean> gridBoxColor = sgGrid.add(new BoolSetting.Builder()
        .name("grid-use-box-color")
        .description("Grid lines in each box's own colour (at grid-color's opacity), instead of grid-color.")
        .defaultValue(true)
        .visible(grid::get)
        .build()
    );

    private final Setting<SettingColor> gridColor = sgGrid.add(new ColorSetting.Builder()
        .name("grid-color")
        .defaultValue(new SettingColor(255, 255, 255, 140))
        .visible(grid::get)
        .build()
    );

    private final Setting<Double> gridThickness = sgGrid.add(new DoubleSetting.Builder()
        .name("grid-thickness")
        .description("Line thickness in blocks (0.0625 = one texture pixel), drawn as flat strips on the face. 0 = thin 1-pixel lines.")
        .defaultValue(0.04)
        .range(0, 0.25)
        .sliderRange(0, 0.15)
        .decimalPlaces(3)
        .visible(grid::get)
        .build()
    );

    private final Setting<Boolean> gridThroughWalls = sgGrid.add(new BoolSetting.Builder()
        .name("grid-through-walls")
        .description("Draw the grid on top of blocks instead of hidden behind them.")
        .defaultValue(false)
        .visible(() -> !com.sacdj.reachthrough.NoEsp.forced() && grid.get())
        .build()
    );

    /** Grid lines on every face of the box near the eye. axis 0/1/2 = x/y/z. */
    private void drawGrid(Render3DEvent event, AABB raw, int rgb) {
        meteordevelopment.meteorclient.renderer.Renderer3D r = gridThroughWalls.get() && !com.sacdj.reachthrough.NoEsp.forced() || event.depthRenderer == null ? event.renderer : event.depthRenderer;
        double R = gridRadius.get();
        net.minecraft.world.phys.Vec3 eye = mc.player.getEyePosition(event.tickDelta);
        double[] e = {eye.x, eye.y, eye.z};
        double[] min = {raw.minX, Math.max(raw.minY, mc.level.getMinY()), raw.minZ};
        double[] max = {raw.maxX, Math.min(raw.maxY, mc.level.getMaxY() + 1), raw.maxZ};
        SettingColor gc = gridColor.get();
        int cr = gridBoxColor.get() ? (rgb >> 16) & 0xFF : gc.r, cg = gridBoxColor.get() ? (rgb >> 8) & 0xFF : gc.g, cb = gridBoxColor.get() ? rgb & 0xFF : gc.b;
        for (int n = 0; n < 3; n++) {
            if (n == 1 ? gridFaces.get() == GridFaces.Walls : gridFaces.get() == GridFaces.TopAndBottom) continue;
            int u = n == 0 ? 1 : 0, v = n == 2 ? 1 : 2;
            // only near the face, and only if you're within the face's extent (plus the radius)
            if (e[u] < min[u] - R || e[u] > max[u] + R || e[v] < min[v] - R || e[v] > max[v] + R) continue;
            for (double plane : new double[]{min[n], max[n]}) {
                double d = Math.abs(e[n] - plane);
                if (d > R) continue;
                double at = plane + (e[n] >= plane ? 0.004 : -0.004);
                int u0 = (int) Math.max(Math.ceil(min[u]), Math.floor(e[u] - R)), u1 = (int) Math.min(Math.floor(max[u]), Math.ceil(e[u] + R));
                int v0 = (int) Math.max(Math.ceil(min[v]), Math.floor(e[v] - R)), v1 = (int) Math.min(Math.floor(max[v]), Math.ceil(e[v] + R));
                for (int a = u0; a <= u1; a++) {
                    for (int b = v0; b <= v1; b++) {
                        double[] p = new double[3];
                        p[n] = at; p[u] = a; p[v] = b;
                        Color cp = gridFade(cr, cg, cb, gc.a, p, e, R);
                        if (b < v1) { // line along v
                            double[] q = p.clone(); q[v] = b + 1;
                            Color cq = gridFade(cr, cg, cb, gc.a, q, e, R);
                            if (cp.a + cq.a > 0) strip(r, p, q, v, u, cp, cq);
                        }
                        if (a < u1) { // line along u
                            double[] q = p.clone(); q[u] = a + 1;
                            Color cq = gridFade(cr, cg, cb, gc.a, q, e, R);
                            if (cp.a + cq.a > 0) strip(r, p, q, u, v, cp, cq);
                        }
                    }
                }
            }
        }
    }

    private static Color gridFade(int r, int g, int b, int a, double[] p, double[] e, double R) {
        double dx = p[0] - e[0], dy = p[1] - e[1], dz = p[2] - e[2];
        double k = Math.max(0, 1 - Math.sqrt(dx * dx + dy * dy + dz * dz) / (R + 0.5));
        return new Color(r, g, b, (int) (a * k * k));
    }

    /** A line from p to q along axis 'along', as a flat strip spread along axis 'across' (or a thin line). */
    private void strip(meteordevelopment.meteorclient.renderer.Renderer3D r, double[] p, double[] q, int along, int across, Color cp, Color cq) {
        double h = gridThickness.get() / 2;
        if (h <= 0) {
            r.line(p[0], p[1], p[2], q[0], q[1], q[2], cp, cq);
            return;
        }
        double[] a1 = p.clone(), a2 = p.clone(), b1 = q.clone(), b2 = q.clone();
        a1[along] -= h; a2[along] -= h; b1[along] += h; b2[along] += h;
        a1[across] -= h; b1[across] -= h; a2[across] += h; b2[across] += h;
        r.quad(a1[0], a1[1], a1[2], b1[0], b1[1], b1[2], b2[0], b2[1], b2[2], a2[0], a2[1], a2[2], cp, cq, cq, cp);
    }

    // ---------------------------------------------------------------- model

    /** One box of an area. c2 is null while unfinished, c1 too for an empty box. anyY = only X/Z count. */
    private static final class Box {
        BlockPos c1, c2;
        boolean anyY;
        /** Optional place name for this box (shown on Discord RPC instead of the area name). */
        String name = "";
        /** Own colour, or null = the area's colour. */
        Integer color;

        Box(BlockPos c1, BlockPos c2, boolean anyY) {
            this.c1 = c1;
            this.c2 = c2;
            this.anyY = anyY;
        }

        boolean complete() { return c1 != null && c2 != null; }

        int minX() { return Math.min(c1.getX(), c2.getX()); }
        int minY() { return Math.min(c1.getY(), c2.getY()); }
        int minZ() { return Math.min(c1.getZ(), c2.getZ()); }
        int maxX() { return Math.max(c1.getX(), c2.getX()); }
        int maxY() { return Math.max(c1.getY(), c2.getY()); }
        int maxZ() { return Math.max(c1.getZ(), c2.getZ()); }

        boolean contains(BlockPos p) {
            return complete() && p.getX() >= minX() && p.getX() <= maxX() && (anyY || (p.getY() >= minY() && p.getY() <= maxY()))
                && p.getZ() >= minZ() && p.getZ() <= maxZ();
        }

        AABB aabb() {
            return anyY ? new AABB(minX(), -64, minZ(), maxX() + 1, 320, maxZ() + 1)
                : new AABB(minX(), minY(), minZ(), maxX() + 1, maxY() + 1, maxZ() + 1);
        }

        long volume() {
            return (long) (maxX() - minX() + 1) * (anyY ? 1 : (maxY() - minY() + 1)) * (maxZ() - minZ() + 1);
        }

        String size() {
            return anyY ? (maxX() - minX() + 1) + "x" + (maxZ() - minZ() + 1) + " any Y"
                : (maxX() - minX() + 1) + "x" + (maxY() - minY() + 1) + "x" + (maxZ() - minZ() + 1);
        }

        String text() {
            StringBuilder sb = new StringBuilder();
            if (!name.isEmpty()) sb.append(name).append(" = ");
            if (c1 != null) sb.append(c1.getX()).append(' ').append(c1.getY()).append(' ').append(c1.getZ());
            if (c2 != null) sb.append(' ').append(c2.getX()).append(' ').append(c2.getY()).append(' ').append(c2.getZ());
            if (anyY) sb.append(" anyy");
            if (color != null) sb.append(String.format(" #%06X", color & 0xFFFFFF));
            return sb.toString().trim();
        }
    }

    /**
     * A named area: one or more boxes. rpc = a place name for Discord RPC only, never somewhere you may
     * mine. off = ignored everywhere (kept, like VL+'s per-region On switch). hidden = not drawn.
     * dim = only counts in this dimension ("" = any).
     */
    private static final class Area {
        String name;
        Integer color;
        boolean rpc, hidden, off;
        String dim = "";
        final List<Box> boxes = new ArrayList<>();

        Area(String name) { this.name = name; }

        boolean mining() { return !rpc; }

        String text() {
            StringBuilder sb = new StringBuilder(name.isEmpty() ? "Area" : name).append(':');
            if (color != null) sb.append(String.format(" #%06X", color & 0xFFFFFF));
            if (rpc) sb.append(" rpc");
            if (hidden) sb.append(" hidden");
            if (off) sb.append(" off");
            if (!dim.isEmpty()) sb.append(" dim=").append(dim);
            for (Box b : boxes) sb.append(" | ").append(b.text());
            return sb.toString();
        }

        long completeBoxes() { return boxes.stream().filter(Box::complete).count(); }
    }

    private static final Pattern NUM = Pattern.compile("-?\\d+");
    private static final Pattern ONLY_NUMS = Pattern.compile("^\\s*-?\\d+([\\s,]+-?\\d+)*\\s*$");
    private static final Pattern HEX = Pattern.compile("#([0-9a-fA-F]{6})");
    private static final Pattern DIM = Pattern.compile("(?i)\\bdim=(\\S+)");
    private static final Pattern FLAG_RPC = Pattern.compile("(?i)\\brpc\\b");
    private static final Pattern FLAG_SHOW = Pattern.compile("(?i)\\bshow\\b");
    private static final Pattern FLAG_HIDDEN = Pattern.compile("(?i)\\bhidden\\b");
    private static final Pattern FLAG_OFF = Pattern.compile("(?i)\\boff\\b");
    private static final Pattern FLAG_ANYY = Pattern.compile("(?i)\\banyy\\b");

    private static String cleanName(String s) {
        return s.replace(":", "").replace("|", "").trim();
    }

    /** Box names can't hold the characters the storage format uses. */
    private static String cleanBoxName(String s) {
        return s.replace(":", "").replace("|", "").replace("=", "").trim();
    }

    /** "[Name = ]x y z x y z [anyy] [#RRGGBB]" */
    private static Box parseBox(String s) {
        String boxName = "";
        int eq = s.indexOf('=');
        if (eq >= 0) {
            boxName = cleanBoxName(s.substring(0, eq));
            s = s.substring(eq + 1);
        }
        Integer boxColor = null;
        Matcher hex = HEX.matcher(s);
        if (hex.find()) {
            boxColor = Integer.parseInt(hex.group(1), 16);
            s = s.substring(0, hex.start()) + s.substring(hex.end()); // its digits aren't coordinates
        }
        Box made = parseBoxCoords(s);
        made.name = boxName;
        made.color = boxColor;
        return made;
    }

    private static Box parseBoxCoords(String s) {
        List<Integer> v = new ArrayList<>();
        Matcher m = NUM.matcher(s);
        while (m.find() && v.size() < 6) v.add(Integer.parseInt(m.group()));
        BlockPos c1 = v.size() >= 3 ? new BlockPos(v.get(0), v.get(1), v.get(2)) : null;
        BlockPos c2 = v.size() >= 6 ? new BlockPos(v.get(3), v.get(4), v.get(5)) : null;
        return new Box(c1, c2, FLAG_ANYY.matcher(s).find());
    }

    /** "Name: #RRGGBB rpc hidden off dim=x | [Box name = ]x y z x y z [anyy] | ..." */
    private static Area parseArea(String line) {
        int colon = line.indexOf(':');
        Area a = new Area(colon >= 0 ? line.substring(0, colon).trim() : "Area");
        String rest = colon >= 0 ? line.substring(colon + 1) : line;
        String[] parts = rest.split("\\|", -1);
        String attrs = parts[0];
        Matcher hex = HEX.matcher(attrs);
        if (hex.find()) a.color = Integer.parseInt(hex.group(1), 16);
        Matcher dim = DIM.matcher(attrs);
        if (dim.find()) a.dim = dim.group(1);
        a.rpc = FLAG_RPC.matcher(attrs).find();
        a.hidden = FLAG_HIDDEN.matcher(attrs).find();
        a.off = FLAG_OFF.matcher(attrs).find();
        for (int k = 1; k < parts.length; k++) a.boxes.add(parseBox(parts[k]));
        return a;
    }

    /**
     * Old one-box-per-line storage -> areas: every mining box goes into one "Mine Area" (keeping the
     * first box's colour); each RPC zone becomes its own RPC area. The old line is kept in the backup.
     */
    private static List<Area> migrate(List<String> old) {
        Map<String, Area> byName = new LinkedHashMap<>();
        List<Area> out = new ArrayList<>();
        for (String line : old) {
            String name = line, coords = "";
            int colon = line.indexOf(':');
            if (colon >= 0) {
                name = line.substring(0, colon);
                coords = line.substring(colon + 1);
            } else if (ONLY_NUMS.matcher(line).matches()) {
                name = "";
                coords = line;
            }
            name = cleanName(name);
            Integer color = null;
            Matcher hex = HEX.matcher(coords);
            if (hex.find()) {
                color = Integer.parseInt(hex.group(1), 16);
                coords = coords.substring(0, hex.start()) + coords.substring(hex.end());
            }
            Box box = parseBox(coords);
            boolean rpc = FLAG_RPC.matcher(coords).find();
            if (rpc) {
                Area a = new Area(name.isEmpty() ? "Zone" : name);
                a.rpc = true;
                a.hidden = !FLAG_SHOW.matcher(coords).find();
                a.color = color;
                a.boxes.add(box);
                out.add(a);
                continue;
            }
            // Every old mining box goes into ONE area: they all counted as one allowed region before
            // anyway (inside any box = ok), and they're usually the layers of the same pit.
            String key = "Mine Area";
            Area a = byName.get(key);
            if (a == null) {
                a = new Area(key);
                a.color = color;
                byName.put(key, a);
                out.add(a);
            }
            a.boxes.add(box);
        }
        return out;
    }

    /** Distinct colours handed out per area (by position in the list) unless an area has its own. */
    private static final int[] PALETTE = {0x78FF78, 0x50D0FF, 0xFFA040, 0xFF60D0, 0xFFE050, 0x6080FF, 0xFF5050, 0xC0FF40, 0xFFFFFF, 0xA070FF};
    private static final String[] PALETTE_NAMES = {"green", "cyan", "orange", "pink", "yellow", "blue", "red", "lime", "white", "purple"};

    private int rgbFor(int i) {
        Area a = areas().get(i);
        if (a.color != null) return a.color;
        if (perAreaColors.get()) return PALETTE[i % PALETTE.length];
        SettingColor c = boxColor.get();
        return (c.r << 16) | (c.g << 8) | c.b;
    }

    private static SettingColor withAlpha(int rgb, int alpha) {
        return new SettingColor((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255, alpha);
    }

    private static String colorName(int rgb) {
        for (int k = 0; k < PALETTE.length; k++) if (PALETTE[k] == rgb) return PALETTE_NAMES[k];
        return String.format("#%06X", rgb);
    }

    private List<String> parsedFrom = List.of();
    private List<Area> parsed = new ArrayList<>();

    private List<Area> areas() {
        if (!legacyBoxes.get().isEmpty()) {
            List<Area> merged = new ArrayList<>(areasFromRaw(areasSetting.get()));
            merged.addAll(migrate(legacyBoxes.get()));
            legacyBoxes.set(new ArrayList<>());
            store(merged);
        }
        followPlot();
        List<String> raw = areasSetting.get();
        if (!raw.equals(parsedFrom)) {
            parsed = areasFromRaw(raw);
            parsedFrom = new ArrayList<>(raw);
        }
        return parsed;
    }

    /** The plot moved (ServerInfo noticed): move the boxes on it with it, by the same whole steps. */
    private void followPlot() {
        int sx = com.sacdj.reachthrough.ServerInfo.plotShiftX(), sz = com.sacdj.reachthrough.ServerInfo.plotShiftZ();
        int dx = sx - boxesShiftX.get(), dz = sz - boxesShiftZ.get();
        if (dx == 0 && dz == 0) return;
        List<Area> list = areasFromRaw(areasSetting.get());
        int moved = 0;
        for (Area a : list) for (Box b : a.boxes) {
            if (b.c1 != null) b.c1 = b.c1.offset(dx, 0, dz);
            if (b.c2 != null) b.c2 = b.c2.offset(dx, 0, dz);
            moved++;
        }
        boxesShiftX.set(sx);
        boxesShiftZ.set(sz);
        store(list);
        if (moved > 0) Notices.info(this, "The Mining Masters plot moved %+d X %+d Z: moved your %d box%s with it.", dx, dz, moved, moved == 1 ? "" : "es");
    }

    private static List<Area> areasFromRaw(List<String> raw) {
        List<Area> out = new ArrayList<>();
        for (String line : raw) if (line != null && !line.isBlank()) out.add(parseArea(line));
        return out;
    }

    /** Areas are edited in place; this writes them back (and to disk). */
    private void store(List<Area> list) {
        List<String> raw = new ArrayList<>();
        for (Area a : list) raw.add(a.text());
        parsed = list;
        parsedFrom = new ArrayList<>(raw);
        areasSetting.set(raw);
        save();
    }

    private void store() { store(areas()); }

    /** Write to disk right away, so areas survive a crash or a killed game. */
    private static void save() {
        try {
            Systems.save();
        } catch (Throwable ignored) {
        }
    }

    /** Once per install (DefaultOn, after the config loads): hud-list-boxes was briefly on by default; switch it off. */
    public static void onceDefaults() {
        var mods = meteordevelopment.meteorclient.systems.modules.Modules.get();
        MineArea m = mods == null ? null : mods.get(MineArea.class);
        if (m == null) return;
        java.nio.file.Path marker = net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().resolve("mining-master").resolve("mine-area-hud-boxes-off");
        if (java.nio.file.Files.exists(marker)) return;
        try {
            java.nio.file.Files.createDirectories(marker.getParent());
            java.nio.file.Files.writeString(marker, "Mine Area hud-list-boxes was switched off once (the HUD shows just the box you're in).\n");
            m.hudBoxes.set(false);
        } catch (java.io.IOException ignored) {}
    }

    private String label(int i) {
        Area a = areas().get(i);
        return a.name.isEmpty() ? "area " + (i + 1) : a.name;
    }

    private static String boxLabel(Box b, int j) {
        return b.name.isEmpty() ? "box " + (j + 1) : b.name;
    }

    /** "Area > box" for the box of area i holding pos (just the area if none does). */
    private String placeLabel(int i, BlockPos pos) {
        List<Box> bs = areas().get(i).boxes;
        for (int j = 0; j < bs.size(); j++) if (bs.get(j).contains(pos)) return label(i) + " \u203A " + boxLabel(bs.get(j), j);
        return label(i);
    }

    private String dimNow() {
        if (mc.level == null) return "";
        try {
            return mc.level.dimension().identifier().toString();
        } catch (Throwable t) {
            return "";
        }
    }

    /** Area counts right now: not switched off, and in its dimension (if it has one). */
    private boolean live(Area a) {
        return !a.off && (a.dim.isEmpty() || a.dim.equals(dimNow()));
    }

    /** Area currently getting new boxes from the mark key (-1 = pick automatically). */
    private int target = -1;
    private WVerticalList panel;
    private GuiTheme panelTheme;

    public MineArea() {
        super(ReachThroughAddon.CATEGORY, "mine-area",
            "Named areas you're allowed to mine in, each made of as many boxes as you need. Manage them in this module's panel, or with Y (mark corner) and U (remove box).");
        Runtime.getRuntime().addShutdownHook(new Thread(MineArea::save, "mine-area-save"));
    }

    // ---------------------------------------------------------------- queries used by other modules

    /** True if Mine Area is on, has at least one finished mining box, and this block is outside all of them. */
    public static boolean outside(BlockPos pos) {
        MineArea ma = get();
        if (ma == null || !ma.isActive()) return false;
        boolean any = false;
        for (Area a : ma.areas()) {
            if (!a.mining() || !ma.live(a)) continue;
            for (Box b : a.boxes) {
                if (!b.complete()) continue;
                any = true;
                if (b.contains(pos)) return false;
            }
        }
        return any;
    }

    /** Index of the first live area with a finished box containing this block (mining first, then RPC if asked), or -1. */
    private int areaIndexAt(BlockPos pos, boolean withRpc) {
        List<Area> list = areas();
        for (int pass = 0; pass < (withRpc ? 2 : 1); pass++) {
            for (int i = 0; i < list.size(); i++) {
                Area a = list.get(i);
                if ((pass == 0) != a.mining() || !live(a)) continue;
                for (Box b : a.boxes) if (b.contains(pos)) return i;
            }
        }
        return -1;
    }

    /** Name of the box this block is in (or, if the box has no name, its area's), live areas only, RPC zones first, or null. */
    public static String boxNameAt(BlockPos pos) {
        MineArea ma = get();
        if (ma == null) return null;
        List<Area> list = ma.areas();
        for (int pass = 0; pass < 2; pass++) {
            for (Area a : list) {
                if ((pass == 0) != a.rpc || !ma.live(a)) continue;
                for (Box b : a.boxes) {
                    if (!b.contains(pos)) continue;
                    if (!b.name.isEmpty()) return b.name;
                    if (!a.name.isEmpty()) return a.name;
                }
            }
        }
        return null;
    }

    /** {lowest Y, highest Y} over the finished mining boxes whose x/z footprint contains this column, or null. */
    public static int[] floorsAt(BlockPos pos) {
        MineArea ma = get();
        if (ma == null || !ma.isActive()) return null;
        int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
        for (Area a : ma.areas()) {
            if (!a.mining() || !ma.live(a)) continue;
            for (Box b : a.boxes) {
                if (!b.complete() || b.anyY) continue;
                if (pos.getX() < b.minX() || pos.getX() > b.maxX() || pos.getZ() < b.minZ() || pos.getZ() > b.maxZ()) continue;
                lo = Math.min(lo, b.minY());
                hi = Math.max(hi, b.maxY());
            }
        }
        return lo == Integer.MAX_VALUE ? null : new int[] {lo, hi};
    }

    /** How far box faces are pushed off block surfaces (0 when Mine Area is off). Faces sit within 2x this. */
    public static double faceOffsetNow() {
        MineArea m = get();
        return m == null || !m.isActive() ? 0 : m.faceOffset.get();
    }

    private static MineArea get() {
        Modules modules = Modules.get();
        return modules == null ? null : modules.get(MineArea.class);
    }

    // ---------------------------------------------------------------- aiming

    private static Freecam freecam() {
        Modules modules = Modules.get();
        Freecam fc = modules == null ? null : modules.get(Freecam.class);
        return fc != null && fc.isActive() ? fc : null;
    }

    /** "Here": the freecam camera's block (corner-at-freecam), else the full block you aim at (skips grass etc.). */
    private BlockPos here() {
        if (mc.player == null || mc.level == null) return null;
        Freecam fc = freecam();
        if (fc != null && freecamPosition.get()) return BlockPos.containing(fc.getX(1f), fc.getY(1f), fc.getZ(1f));
        Vec3 start;
        Vec3 dir;
        if (fc != null) {
            start = new Vec3(fc.getX(1f), fc.getY(1f), fc.getZ(1f));
            dir = Vec3.directionFromRotation((float) fc.getPitch(1f), (float) fc.getYaw(1f));
        } else if (!mc.options.getCameraType().isFirstPerson()) {
            Camera cam = mc.gameRenderer.mainCamera();
            Vector3fc f = cam.forwardVector();
            start = cam.position();
            dir = new Vec3(f.x(), f.y(), f.z());
        } else {
            start = mc.player.getEyePosition();
            dir = mc.player.getViewVector(1f);
        }
        BlockHitResult hit = mc.level.clip(new ClipContext(start, start.add(dir.scale(aimRange.get())),
            ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
        return hit.getType() == HitResult.Type.BLOCK ? hit.getBlockPos().immutable() : null;
    }

    /** {area, box} the remove key would delete: the smallest drawn box "here" is in, else one you stand in. null if none. */
    private int[] aimedBox() {
        List<Area> list = areas();
        BlockPos aim = here();
        BlockPos feet = mc.player == null ? null : mc.player.blockPosition();
        for (BlockPos p : new BlockPos[] {aim, feet, feet == null ? null : feet.below()}) {
            if (p == null) continue;
            int[] best = null;
            long bestVol = Long.MAX_VALUE;
            for (int i = 0; i < list.size(); i++) {
                Area a = list.get(i);
                if (a.hidden || !live(a)) continue;
                for (int j = 0; j < a.boxes.size(); j++) {
                    Box b = a.boxes.get(j);
                    // Smallest wins, so a small box inside a big one can still be picked.
                    if (b.contains(p) && b.volume() < bestVol) { bestVol = b.volume(); best = new int[] {i, j}; }
                }
            }
            if (best != null) return best;
        }
        return null;
    }

    private void say(String msg) {
        Notices.overlay(this, msg);
    }

    // ---------------------------------------------------------------- actions (shared by keys and panel)

    private void setCorner(int ai, int bi, int corner, BlockPos pos) {
        List<Area> list = areas();
        if (ai < 0 || ai >= list.size() || bi < 0 || bi >= list.get(ai).boxes.size()) return;
        if (pos == null) {
            say("nothing 'here' - aim at a block (range " + aimRange.get().intValue() + ") or use Freecam");
            return;
        }
        Box b = list.get(ai).boxes.get(bi);
        if (corner == 1) b.c1 = pos;
        else b.c2 = pos;
        store();
        if (!isActive()) toggle();
        say(label(ai) + " box " + (bi + 1) + ": corner " + corner + " set"
            + (b.complete() ? " (" + b.size() + ")" : " - now set corner " + (corner == 1 ? 2 : 1)));
    }

    private int newArea(String name, boolean rpc) {
        List<Area> list = areas();
        Area a = new Area(name != null ? name : (rpc ? "Zone " : "Area ") + (list.size() + 1));
        a.rpc = rpc;
        list.add(a);
        store();
        target = list.size() - 1;
        return target;
    }

    private int addBox(int ai) {
        List<Area> list = areas();
        if (ai < 0 || ai >= list.size()) return -1;
        list.get(ai).boxes.add(new Box(null, null, list.get(ai).rpc));
        store();
        return list.get(ai).boxes.size() - 1;
    }

    private void deleteArea(int i) {
        List<Area> list = areas();
        if (i < 0 || i >= list.size()) return;
        String l = label(i);
        list.remove(i);
        if (target == i) target = -1;
        else if (target > i) target--;
        store();
        say("deleted area " + l);
    }

    private void deleteBox(int ai, int bi) {
        List<Area> list = areas();
        if (ai < 0 || ai >= list.size() || bi < 0 || bi >= list.get(ai).boxes.size()) return;
        list.get(ai).boxes.remove(bi);
        store();
        say("deleted box " + (bi + 1) + " of " + label(ai) + " (" + list.get(ai).boxes.size() + " left)");
    }

    /** Where mark-key boxes go: the chosen target, else the area you're standing in, else the last area. */
    private int targetIndex() {
        List<Area> list = areas();
        if (target >= 0 && target < list.size()) return target;
        if (mc.player != null) {
            int in = areaIndexAt(mc.player.blockPosition(), true);
            if (in < 0) in = areaIndexAt(mc.player.blockPosition().below(), true);
            if (in >= 0) return in;
        }
        return list.isEmpty() ? -1 : list.size() - 1;
    }

    private boolean ready() {
        return mc.player != null && mc.level != null && com.sacdj.reachthrough.ActivationWatchdog.keysFree();
    }

    private void mark() {
        if (!ready()) return;
        BlockPos pos = here();
        if (pos == null) {
            say("not aiming at a block (range " + aimRange.get().intValue() + ")");
            return;
        }
        List<Area> list = areas();
        for (int i = 0; i < list.size(); i++) {
            List<Box> bs = list.get(i).boxes;
            for (int j = 0; j < bs.size(); j++) {
                if (bs.get(j).c1 == null) { setCorner(i, j, 1, pos); return; }
                if (bs.get(j).c2 == null) { setCorner(i, j, 2, pos); return; }
            }
        }
        int ai = targetIndex();
        if (ai < 0) ai = newArea(null, false);
        target = ai;
        setCorner(ai, addBox(ai), 1, pos);
    }

    private void newAreaFromKey() {
        if (!ready()) return;
        int ai = newArea(null, false);
        say("new area " + label(ai) + " - press " + markKey.get() + " to mark its first box");
        refreshPanel();
    }

    private void removeAimed() {
        if (!ready()) return;
        int[] ab = aimedBox();
        if (ab == null) {
            say("aim at (or stand in) a box to delete it");
            return;
        }
        deleteBox(ab[0], ab[1]);
    }

    // ---------------------------------------------------------------- panel

    @Override
    public WWidget getWidget(GuiTheme theme) {
        panelTheme = theme;
        panel = theme.verticalList();
        fillPanel();
        return panel;
    }

    /** Meteor's full colour picker for one area. */
    private void openColorPicker(int i, Runnable after) {
        openColorPicker(i, -1, after);
    }

    /** bi >= 0: that box's own colour; otherwise the area's. */
    private void openColorPicker(int i, int bi, Runnable after) {
        Box box = bi >= 0 ? areas().get(i).boxes.get(bi) : null;
        int rgb = box != null && box.color != null ? box.color : rgbFor(i);
        java.util.function.IntConsumer put = v -> { if (box != null) box.color = v; else areas().get(i).color = v; };
        Setting<SettingColor> tmp = new ColorSetting.Builder()
            .name("area-color")
            .defaultValue(new SettingColor((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255, 255))
            .onChanged(c -> { put.accept((c.r << 16) | (c.g << 8) | c.b); store(); })
            .build();
        meteordevelopment.meteorclient.gui.screens.settings.ColorSettingScreen scr = new meteordevelopment.meteorclient.gui.screens.settings.ColorSettingScreen(panelTheme, tmp);
        scr.action = () -> { put.accept((tmp.get().r << 16) | (tmp.get().g << 8) | tmp.get().b); store(); };
        if (after != null) scr.onClosed(after);
        mc.gui.setScreen(scr);
    }

    private void refreshPanel() {
        if (panel != null && panelTheme != null) {
            panel.clear();
            fillPanel();
        }
    }

    private void openEditor(int i) {
        AreaScreen s = new AreaScreen(panelTheme, i);
        s.onClosed(this::refreshPanel);
        mc.gui.setScreen(s);
    }

    private void fillPanel() {
        GuiTheme theme = panelTheme;
        List<Area> list = areas();

        panel.add(theme.label("Each area is one or more boxes: inside any box = inside the area. " + markKey.get()
            + " marks corners (new boxes go into the Target area), " + removeKey.get() + " deletes the box you aim at.", 500));

        WTable table = panel.add(theme.table()).expandX().widget();
        if (list.isEmpty()) {
            table.add(theme.label("No areas yet. Press \"New area\", or just press " + markKey.get() + " in-game."));
            table.row();
        }
        int tgt = targetIndex();
        for (int idx = 0; idx < list.size(); idx++) {
            final int i = idx;
            Area a = list.get(i);

            WButton tb = table.add(theme.button(i == tgt ? "> Target" : "Target")).widget();
            tb.tooltip = "New boxes from the mark key go into this area.";
            tb.action = () -> { target = i; refreshPanel(); };

            WTextBox name = table.add(theme.textBox(a.name)).minWidth(110).widget();
            name.actionOnUnfocused = () -> {
                String n = cleanName(name.get());
                if (i < areas().size() && !n.equals(areas().get(i).name)) {
                    areas().get(i).name = n;
                    store();
                }
            };

            long done = a.completeBoxes();
            String status = done + (done == 1 ? " box" : " boxes") + (done < a.boxes.size() ? " (+" + (a.boxes.size() - done) + " unfinished)" : "")
                + (a.dim.isEmpty() ? "" : "  [" + shortDim(a.dim) + "]");
            table.add(theme.label(status)).expandCellX();

            WButton type = table.add(theme.button(a.rpc ? "RPC zone" : "Mining")).widget();
            type.tooltip = "Mining = you may mine inside it. RPC zone = only a place name for Discord RPC ({area}); never lets you mine there.";
            type.action = () -> { Area x = areas().get(i); x.rpc = !x.rpc; if (x.rpc) x.hidden = true; store(); refreshPanel(); };

            WButton on = table.add(theme.button(a.off ? "Off" : "On")).widget();
            on.tooltip = "Off = the area is kept but ignored everywhere (mining, RPC, drawing).";
            on.action = () -> { areas().get(i).off = !areas().get(i).off; store(); refreshPanel(); };

            WButton vis = table.add(theme.button(a.hidden ? "Hidden" : "Shown")).widget();
            vis.tooltip = "Draw this area's boxes. Hidden areas still count.";
            vis.action = () -> { areas().get(i).hidden = !areas().get(i).hidden; store(); refreshPanel(); };

            WButton col = table.add(theme.button(colorName(rgbFor(i)))).widget();
            col.tooltip = "Pick any colour for this area.";
            col.action = () -> openColorPicker(i, null);

            WButton edit = table.add(theme.button("Edit")).widget();
            edit.tooltip = "Boxes and corners: type coordinates, or set them from where you aim / stand.";
            edit.action = () -> openEditor(i);

            WButton copy = table.add(theme.button("Copy")).widget();
            copy.tooltip = "Copy this area as text (paste it back with \"Paste area\").";
            copy.action = () -> mc.keyboardHandler.setClipboard(areas().get(i).text());

            WMinus del = table.add(theme.minus()).widget();
            del.tooltip = "Delete the whole area.";
            del.action = () -> { deleteArea(i); refreshPanel(); };
            table.row();
        }

        WHorizontalList buttons = panel.add(theme.horizontalList()).widget();
        WButton add = buttons.add(theme.button("New area")).widget();
        add.action = () -> { newArea(null, false); refreshPanel(); };
        WButton addHere = buttons.add(theme.button("New area, corner 1 here")).widget();
        addHere.action = () -> {
            int ai = newArea(null, false);
            setCorner(ai, addBox(ai), 1, here());
            refreshPanel();
        };
        WButton addZone = buttons.add(theme.button("New RPC zone, corner 1 here")).widget();
        addZone.action = () -> {
            int ai = newArea(null, true);
            setCorner(ai, addBox(ai), 1, here());
            refreshPanel();
        };
        WButton paste = buttons.add(theme.button("Paste area")).widget();
        paste.tooltip = "Add an area copied with its Copy button.";
        paste.action = () -> {
            String clip = mc.keyboardHandler.getClipboard();
            if (clip == null || clip.indexOf(':') < 0) { say("clipboard has no area"); return; }
            List<Area> l = areas();
            for (String line : clip.split("\\R")) if (line.indexOf(':') >= 0) l.add(parseArea(line.trim()));
            store();
            refreshPanel();
        };
        WButton clear = buttons.add(theme.button("Delete all")).widget();
        clear.action = () -> {
            store(new ArrayList<>());
            target = -1;
            refreshPanel();
        };
    }

    private static String shortDim(String dim) {
        int c = dim.indexOf(':');
        return c >= 0 && dim.startsWith("minecraft:") ? dim.substring(c + 1) : dim;
    }

    /** One area's boxes: VL+-style editor with typed coordinates and set-from-aim / set-from-position buttons. */
    private class AreaScreen extends WindowScreen {
        private final int ai;

        AreaScreen(GuiTheme theme, int ai) {
            super(theme, "Edit Area");
            this.ai = ai;
        }

        private void rebuild() {
            clear();
            initWidgets();
        }

        @Override
        public void initWidgets() {
            if (ai >= areas().size()) return;
            Area a = areas().get(ai);
            WTable t = add(theme.table()).expandX().widget();

            t.add(theme.label("Name"));
            WTextBox name = t.add(theme.textBox(a.name)).expandX().widget();
            name.action = () -> { a.name = cleanName(name.get()); store(); };
            t.row();

            t.add(theme.label("Type"));
            WHorizontalList typeRow = t.add(theme.horizontalList()).expandCellX().widget();
            typeRow.add(theme.button(a.rpc ? "RPC zone" : "Mining")).widget().action = () -> { a.rpc = !a.rpc; store(); rebuild(); };
            typeRow.add(theme.button(a.off ? "Off" : "On")).widget().action = () -> { a.off = !a.off; store(); rebuild(); };
            typeRow.add(theme.button(a.hidden ? "Hidden" : "Shown")).widget().action = () -> { a.hidden = !a.hidden; store(); rebuild(); };
            typeRow.add(theme.button("Colour: " + colorName(rgbFor(ai)))).widget().action = () -> openColorPicker(ai, null);
            WButton tgt = typeRow.add(theme.button(targetIndex() == ai ? "> Target" : "Make target")).widget();
            tgt.tooltip = "New boxes from the mark key go into this area.";
            tgt.action = () -> { target = ai; rebuild(); };
            t.row();

            t.add(theme.label("Dimension: " + (a.dim.isEmpty() ? "any" : shortDim(a.dim))));
            WHorizontalList dimRow = t.add(theme.horizontalList()).expandCellX().widget();
            dimRow.add(theme.button("This dimension only")).widget().action = () -> { a.dim = dimNow(); store(); rebuild(); };
            dimRow.add(theme.button("Any")).widget().action = () -> { a.dim = ""; store(); rebuild(); };
            t.row();

            t.add(theme.horizontalSeparator()).expandX();
            t.row();

            if (a.boxes.isEmpty()) {
                t.add(theme.label("No boxes yet - add one below."));
                t.row();
            }
            for (int idx = 0; idx < a.boxes.size(); idx++) {
                final int bi = idx;
                Box b = a.boxes.get(bi);
                String status = b.complete() ? b.size() + (b.anyY ? "" : "  Y " + b.minY() + "-" + b.maxY())
                    : b.c1 != null ? "corner 1 only" : "no corners";

                t.add(theme.label("Box " + (bi + 1)));
                WHorizontalList head = t.add(theme.horizontalList()).expandCellX().widget();
                head.add(theme.label(status));
                WButton ay = head.add(theme.button(b.anyY ? "Y: any" : "Y: box")).widget();
                ay.tooltip = "Y: any = only X/Z count (full-height column). Y: box = the box's own Y range.";
                ay.action = () -> { b.anyY = !b.anyY; store(); rebuild(); };
                WButton bcol = head.add(theme.button(b.color != null ? "Colour: " + colorName(b.color) : "Colour: area's")).widget();
                bcol.tooltip = "This box's own colour. Leave it on the area's colour to match the rest of the area.";
                bcol.action = () -> openColorPicker(ai, bi, this::rebuild);
                if (b.color != null) {
                    WButton reset = head.add(theme.button("Use area's")).widget();
                    reset.action = () -> { b.color = null; store(); rebuild(); };
                }
                WButton dup = head.add(theme.button("Duplicate")).widget();
                dup.tooltip = "Copy this box (e.g. to make the next layer, then change its Y).";
                dup.action = () -> { Box copy = new Box(b.c1, b.c2, b.anyY); copy.name = b.name; copy.color = b.color; a.boxes.add(bi + 1, copy); store(); rebuild(); };
                WMinus del = head.add(theme.minus()).widget();
                del.action = () -> { deleteBox(ai, bi); rebuild(); };
                t.row();

                t.add(theme.label("  Name"));
                WTextBox boxName = t.add(theme.textBox(b.name, a.name.isEmpty() ? "place name (optional)" : a.name)).expandX().widget();
                boxName.tooltip = "Optional. Shown on Discord RPC while you're in this box, instead of the area's name.";
                boxName.action = () -> { b.name = cleanBoxName(boxName.get()); store(); };
                t.row();

                cornerRow(t, b, 1);
                cornerRow(t, b, 2);
                t.add(theme.horizontalSeparator()).expandX();
                t.row();
            }

            WHorizontalList buttons = add(theme.horizontalList()).widget();
            buttons.add(theme.button("Add box")).widget().action = () -> { addBox(ai); rebuild(); };
            buttons.add(theme.button("Add box, corner 1 at aim")).widget().action = () -> {
                int bi = addBox(ai);
                setCorner(ai, bi, 1, here());
                rebuild();
            };
            buttons.add(theme.button("Add box, corner 1 at my pos")).widget().action = () -> {
                int bi = addBox(ai);
                if (mc.player != null) setCorner(ai, bi, 1, mc.player.blockPosition());
                rebuild();
            };
        }

        private void cornerRow(WTable t, Box b, int corner) {
            BlockPos c = corner == 1 ? b.c1 : b.c2;
            t.add(theme.label("  Corner " + corner));
            WHorizontalList row = t.add(theme.horizontalList()).expandCellX().widget();
            if (c != null) {
                WIntEdit x = row.add(theme.intEdit(c.getX(), -30000000, 30000000, true)).widget();
                WIntEdit y = row.add(theme.intEdit(c.getY(), -2032, 2032, true)).widget();
                WIntEdit z = row.add(theme.intEdit(c.getZ(), -30000000, 30000000, true)).widget();
                Runnable apply = () -> {
                    BlockPos p = new BlockPos(x.get(), y.get(), z.get());
                    if (corner == 1) b.c1 = p;
                    else b.c2 = p;
                    store();
                };
                x.action = apply;
                y.action = apply;
                z.action = apply;
            } else {
                row.add(theme.label("not set"));
            }
            row.add(theme.button("Aim here")).widget().action = () -> {
                BlockPos p = here();
                if (p == null) { say("not aiming at a block"); return; }
                if (corner == 1) b.c1 = p;
                else b.c2 = p;
                store();
                rebuild();
            };
            row.add(theme.button("My pos")).widget().action = () -> {
                if (mc.player == null) return;
                if (corner == 1) b.c1 = mc.player.blockPosition();
                else b.c2 = mc.player.blockPosition();
                store();
                rebuild();
            };
            t.row();
        }
    }

    // ---------------------------------------------------------------- HUD

    public List<StatusHud.Line> hudLines() {
        List<StatusHud.Line> out = new ArrayList<>();
        if (!isActive()) {
            out.add(new StatusHud.Line("Mine Area: off  (" + markKey.get() + " to mark)", StatusHud.OFF));
            return out;
        }
        List<Area> list = areas();
        long mining = list.stream().filter(a -> a.mining() && live(a) && a.completeBoxes() > 0).count();
        long zones = list.stream().filter(a -> a.rpc && live(a) && a.completeBoxes() > 0).count();
        out.add(new StatusHud.Line("Mine Area: " + mining + (mining == 1 ? " area" : " areas") + (zones > 0 ? ", " + zones + " RPC zone" + (zones == 1 ? "" : "s") : "")
            + (freecam() != null ? (freecamPosition.get() ? "  [freecam position]" : "  [freecam aim]") : ""),
            mining == 0 ? StatusHud.WARN : StatusHud.ON));
        if (mc.player != null && mining + zones > 0) {
            BlockPos feet = mc.player.blockPosition();
            int in = areaIndexAt(feet, true);
            if (in < 0) in = areaIndexAt(feet.below(), true);
            BlockPos at = in >= 0 && areaIndexAt(feet, true) < 0 ? feet.below() : feet;
            out.add(in >= 0 ? new StatusHud.Line("In: " + placeLabel(in, at), StatusHud.ON) : new StatusHud.Line("In: no area", StatusHud.OFF));
            if (hudBoxes.get()) {
                for (int i = 0; i < list.size(); i++) {
                    Area a = list.get(i);
                    if (!live(a) || a.completeBoxes() == 0) continue;
                    out.add(new StatusHud.Line(label(i) + (a.rpc ? " (RPC)" : "") + ":", i == in ? StatusHud.ON : StatusHud.OFF));
                    for (int j = 0; j < a.boxes.size(); j++) {
                        Box b = a.boxes.get(j);
                        if (!b.complete()) continue;
                        boolean here = b.contains(at);
                        out.add(new StatusHud.Line((here ? "  \u25B6 " : "     ") + boxLabel(b, j)
                            + (b.anyY ? "" : "  Y " + b.minY() + "-" + b.maxY()), here ? StatusHud.ON : StatusHud.OFF));
                    }
                }
            }
        }
        BlockPos aim = mc.player == null ? null : here();
        for (int i = 0; i < list.size(); i++) {
            List<Box> bs = list.get(i).boxes;
            for (int j = 0; j < bs.size(); j++) {
                Box b = bs.get(j);
                if (b.complete()) continue;
                String size = b.c1 != null && aim != null ? " (" + new Box(b.c1, aim, b.anyY).size() + ")" : "";
                out.add(new StatusHud.Line(label(i) + " box " + (j + 1) + ": " + markKey.get() + " sets corner " + (b.c1 == null ? 1 : 2) + size, StatusHud.WARN));
                return out;
            }
        }
        int tgt = targetIndex();
        if (tgt >= 0) out.add(new StatusHud.Line("New boxes go to: " + label(tgt), StatusHud.OFF));
        if (aim != null && mining > 0) {
            int ai = areaIndexAt(aim, false);
            out.add(ai >= 0 ? new StatusHud.Line("Aimed block: inside (" + placeLabel(ai, aim) + ")", StatusHud.ON) : new StatusHud.Line("Aimed block: outside", StatusHud.BAD));
        }
        return out;
    }

    @Override
    public String getInfoString() {
        return Long.toString(areas().stream().filter(a -> a.mining() && live(a) && a.completeBoxes() > 0).count());
    }

    // ---------------------------------------------------------------- render (driven by the always-on listener)

    public void drawFromListener(Render3DEvent event) {
        if (isActive() || alwaysRender.get()) draw(event);
    }

    private void draw(Render3DEvent event) {
        if ((!render.get() && !grid.get()) || mc.player == null) return;
        boolean boxes = render.get() && !(grid.get() && gridOnly.get());
        meteordevelopment.meteorclient.renderer.Renderer3D r = (noEsp.get() || com.sacdj.reachthrough.NoEsp.forced()) && event.depthRenderer != null ? event.depthRenderer : event.renderer;
        List<Area> list = areas();
        boolean anyUnfinished = list.stream().anyMatch(a -> a.boxes.stream().anyMatch(b -> !b.complete()));
        boolean showAim = markerOnlyFreecam.get() ? freecam() != null : freecam() != null || anyUnfinished;
        boolean removeHeld = com.sacdj.reachthrough.ActivationWatchdog.keysFree() && removeKey.get().isPressed();
        BlockPos aim = showAim || anyUnfinished ? here() : null;
        int[] aimed = removeHeld ? aimedBox() : null;

        for (int i = 0; i < list.size(); i++) {
            Area a = list.get(i);
            if (!live(a)) continue;
            int rgb = rgbFor(i);
            for (int j = 0; j < a.boxes.size(); j++) {
                Box b = a.boxes.get(j);
                if (!b.complete()) {
                    // Unfinished boxes are always previewed (even in hidden areas) so you can see what you're marking.
                    if (b.c1 != null && render.get()) {
                        Box live = new Box(b.c1, aim != null ? aim : b.c1, b.anyY);
                        r.box(live.aabb().deflate(0.005), previewColor.get(), previewColor.get(), ShapeMode.Lines, 0);
                    }
                    continue;
                }
                if (a.hidden) continue;
                boolean isAimed = aimed != null && aimed[0] == i && aimed[1] == j;
                int brgb = b.color != null ? b.color : rgb; // a box's own colour beats its area's
                if (grid.get()) drawGrid(event, b.aabb(), brgb);
                if (!boxes) continue;
                SettingColor c = isAimed ? aimedBoxColor.get() : withAlpha(brgb, boxColor.get().a);
                // Sides/bottom pulled in a hair, top lifted a hair above the surface: no flicker, and the top face stays visible.
                AABB raw = b.aabb();
                double off = faceOffset.get();
                AABB bb = new AABB(raw.minX + off, raw.minY + off, raw.minZ + off, raw.maxX - off, raw.maxY + off, raw.maxZ - off);
                SettingColor side = boundingBox.get() ? (isAimed ? fillColor.get() : withAlpha(brgb, fillColor.get().a)) : c;
                if (boundingBox.get() && smartFaces.get()) {
                    if (hideWalls.get()) {
                        r.sideHorizontal(bb.minX, bb.minY, bb.minZ, bb.maxX, bb.maxZ, side, c, ShapeMode.Lines);
                        r.sideHorizontal(bb.minX, bb.maxY, bb.minZ, bb.maxX, bb.maxZ, side, c, ShapeMode.Lines);
                    } else {
                        r.box(bb, side, c, ShapeMode.Lines, 0);
                    }
                    for (double[] q : smartQuads(raw, off, hideWalls.get())) drawQuad(r, q, side);
                } else {
                    ShapeMode mode = boundingBox.get() ? ShapeMode.Both : ShapeMode.Lines;
                    if (hideWalls.get()) {
                        r.sideHorizontal(bb.minX, bb.minY, bb.minZ, bb.maxX, bb.maxZ, side, c, mode);
                        r.sideHorizontal(bb.minX, bb.maxY, bb.minZ, bb.maxX, bb.maxZ, side, c, mode);
                    } else {
                        r.box(bb, side, c, mode, 0);
                    }
                }
            }
        }
        if (aim != null && showAim && render.get()) {
            r.box(new AABB(aim).inflate(0.02), previewColor.get(), previewColor.get(), ShapeMode.Lines, 0);
        }
    }

    // ---------------------------------------------------------------- smart faces

    private record FaceCache(long time, double off, boolean noWalls, List<double[]> quads) {}
    private final java.util.Map<AABB, FaceCache> faceCache = new java.util.HashMap<>();
    private static final int MAX_FACE_CELLS = 40_000;

    /**
     * Fill quads for a box: {axis(0=x,1=y,2=z), plane, u1, u2, v1, v2}. Each block cell of a face is pushed
     * out (by off) when the terrain face there is visible from outside (solid inside, open outside), else in
     * (by 2*off). Outward and inward nudges differ, so faces of two touching boxes never land on the same plane.
     * Rebuilt once a second so it follows mined/placed blocks.
     */
    private List<double[]> smartQuads(AABB box, double off, boolean noWalls) {
        long now = System.currentTimeMillis();
        FaceCache fc = faceCache.get(box);
        if (fc != null && now - fc.time() < 1000 && fc.off() == off && fc.noWalls() == noWalls) return fc.quads();
        if (faceCache.size() > 64) faceCache.clear();

        int x1 = (int) box.minX, y1 = (int) box.minY, z1 = (int) box.minZ;
        int x2 = (int) box.maxX, y2 = (int) box.maxY, z2 = (int) box.maxZ;
        List<double[]> out = new ArrayList<>();
        // axis 1 (y): u = x, v = z.  axis 0 (x): u = z, v = y.  axis 2 (z): u = x, v = y.
        face(out, 1, y1, +1, x1, x2, z1, z2, off);
        face(out, 1, y2, -1, x1, x2, z1, z2, off);
        if (!noWalls) {
            face(out, 0, x1, +1, z1, z2, y1, y2, off);
            face(out, 0, x2, -1, z1, z2, y1, y2, off);
            face(out, 2, z1, +1, x1, x2, y1, y2, off);
            face(out, 2, z2, -1, x1, x2, y1, y2, off);
        }
        faceCache.put(box, new FaceCache(now, off, noWalls, out));
        return out;
    }

    /** One face. inside = +1 if the box is on the positive side of the plane, -1 if on the negative side. */
    private void face(List<double[]> out, int axis, int plane, int inside, int u1, int u2, int v1, int v2, double off) {
        long cells = (long) (u2 - u1) * (v2 - v1);
        if (cells <= 0) return;
        double outward = -inside * off;      // toward the outside of the box
        double inward = inside * 2 * off;    // toward the inside of the box
        if (cells > MAX_FACE_CELLS || mc.level == null) {
            out.add(new double[] {axis, plane + inward, u1, u2, v1, v2});
            return;
        }
        BlockPos.MutableBlockPos in = new BlockPos.MutableBlockPos(), outPos = new BlockPos.MutableBlockPos();
        int inCell = inside > 0 ? plane : plane - 1, outCell = inside > 0 ? plane - 1 : plane;
        for (int v = v1; v < v2; v++) {
            int runStart = u1;
            double runOff = Double.NaN;
            for (int u = u1; u <= u2; u++) {
                double o = Double.NaN;
                if (u < u2) {
                    set(in, axis, inCell, u, v);
                    set(outPos, axis, outCell, u, v);
                    boolean solidIn = mc.level.getBlockState(in).canOcclude();
                    boolean solidOut = mc.level.getBlockState(outPos).canOcclude();
                    o = solidIn && !solidOut ? outward : inward;
                }
                if (u == u2 || o != runOff) {
                    if (!Double.isNaN(runOff)) out.add(new double[] {axis, plane + runOff, runStart, u, v, v + 1});
                    runStart = u;
                    runOff = o;
                }
            }
        }
    }

    private static void set(BlockPos.MutableBlockPos p, int axis, int a, int u, int v) {
        if (axis == 1) p.set(u, a, v);
        else if (axis == 0) p.set(a, v, u);
        else p.set(u, v, a);
    }

    private static void drawQuad(meteordevelopment.meteorclient.renderer.Renderer3D r, double[] q, SettingColor color) {
        double p = q[1], u1 = q[2], u2 = q[3], v1 = q[4], v2 = q[5];
        switch ((int) q[0]) {
            case 1 -> r.quadHorizontal(u1, p, v1, u2, v2, color);
            case 0 -> r.quad(p, v1, u1, p, v2, u1, p, v2, u2, p, v1, u2, color);
            default -> r.quad(u1, v1, p, u2, v1, p, u2, v2, p, u1, v2, p, color);
        }
    }
}
