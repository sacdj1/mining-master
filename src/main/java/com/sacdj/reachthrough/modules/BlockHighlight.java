package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.ReachThroughAddon;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.ChunkDataEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.Renderer3D;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.ColorListSetting;
import meteordevelopment.meteorclient.settings.ColorSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.StringListSetting;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Block Highlight (after SSBU's): a translucent colour overlay on the visible faces of matching blocks near you.
 * Not ESP: it is depth-tested (hidden behind walls like any normal object) and only faces that touch an open
 * block are drawn. Fully buried blocks are skipped during the scan.
 *
 * Pattern lines: "<block> [fill colour] [border colour]". "<block>" is part of a block id ("ore" matches every ore,
 * "stained_glass" every stained glass) or a full id ("minecraft:stone" = only that one). Colours: #RRGGBB, #RRGGBBAA
 * or a name (red, gold, aqua, lime, ...).
 */
@Works(Works.Where.Anywhere)
@PlotSwitch(PlotSwitch.Mode.On)
public class BlockHighlight extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgColor = settings.createGroup("Fill Colour");
    private final SettingGroup sgBorder = settings.createGroup("Border");

    public enum ColorMode { Flat, ColorCycle, Rgb }

    // General

    private final Setting<List<String>> patterns = sgGeneral.add(new StringListSetting.Builder()
        .name("blocks")
        .description("One per line: \"<block> [fill colour] [border colour]\". <block> is part of an id (\"ore\" = every ore) or a full id (\"minecraft:stone\"). Colours: #RRGGBB, #RRGGBBAA or a name like red, gold, aqua.")
        .defaultValue(new ArrayList<>(List.of("diamond_ore aqua", "emerald_ore lime", "gold_ore gold", "ancient_debris #8B5A2B")))
        .onChanged(v -> rebuild = true)
        .build()
    );

    private final Setting<Boolean> exactMatch = sgGeneral.add(new BoolSetting.Builder()
        .name("exact-match")
        .description("Each line matches only the block with exactly that name (\"stone\" = stone, not cobblestone or stone_bricks). "
            + "Off: a line matches any block whose id contains it; start a line with = to make just that line exact (\"=stone red\").")
        .defaultValue(false)
        .onChanged(v -> rebuild = true)
        .build()
    );

    private final Setting<Integer> radius = sgGeneral.add(new IntSetting.Builder()
        .name("scan-radius")
        .description("How far around you to look for matching blocks.")
        .defaultValue(16)
        .range(2, 48)
        .sliderRange(4, 32)
        .build()
    );

    private final Setting<Boolean> squareRadius = sgGeneral.add(new BoolSetting.Builder()
        .name("square-radius")
        .description("Scan a cube instead of a sphere.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Integer> maxBlocks = sgGeneral.add(new IntSetting.Builder()
        .name("max-blocks")
        .description("Stop after this many highlighted blocks (the nearest ones are kept).")
        .defaultValue(3000)
        .range(50, 20000)
        .sliderRange(500, 8000)
        .build()
    );

    private final Setting<Boolean> respectShape = sgGeneral.add(new BoolSetting.Builder()
        .name("respect-block-shape")
        .description("Highlight slabs, stairs, chests etc. with their real outline box instead of a full cube.")
        .defaultValue(false)
        .onChanged(v -> rebuild = true)
        .build()
    );

    private final Setting<Double> faceOffset = sgGeneral.add(new DoubleSetting.Builder()
        .name("face-offset")
        .description("How far the overlay floats off the block surface (stops flicker).")
        .defaultValue(0.003)
        .range(0.0005, 0.05)
        .sliderRange(0.001, 0.02)
        .decimalPlaces(4)
        .build()
    );

    // Fill colour

    private final Setting<SettingColor> fillColor = sgColor.add(new ColorSetting.Builder()
        .name("fill-color")
        .description("Fill colour for lines without their own colour. Its alpha sets the transparency of every fill.")
        .defaultValue(new SettingColor(255, 100, 0, 90))
        .build()
    );

    private final Setting<ColorMode> fillMode = sgColor.add(new EnumSetting.Builder<ColorMode>()
        .name("fill-mode")
        .description("Flat = the block's colour. ColorCycle = fade through the list below. Rgb = smooth rainbow. Every block runs on its own offset so they don't all flash together.")
        .defaultValue(ColorMode.Flat)
        .build()
    );

    private final Setting<List<SettingColor>> cycleColors = sgColor.add(new ColorListSetting.Builder()
        .name("cycle-colors")
        .description("Colours for ColorCycle, in order (loops).")
        .defaultValue(new ArrayList<>(List.of(new SettingColor(255, 60, 60), new SettingColor(255, 170, 0), new SettingColor(255, 255, 80),
            new SettingColor(85, 255, 85), new SettingColor(85, 255, 255), new SettingColor(255, 85, 255))))
        .visible(() -> fillMode.get() == ColorMode.ColorCycle)
        .build()
    );

    private final Setting<Double> cycleSeconds = sgColor.add(new DoubleSetting.Builder()
        .name("cycle-seconds")
        .description("Seconds to fade from one colour to the next.")
        .defaultValue(1.5)
        .range(0.1, 20)
        .sliderRange(0.2, 5)
        .visible(() -> fillMode.get() == ColorMode.ColorCycle)
        .build()
    );

    private final Setting<Double> rgbSpeed = sgColor.add(new DoubleSetting.Builder()
        .name("rgb-speed")
        .description("Full rainbow turns per second.")
        .defaultValue(0.2)
        .range(0, 5)
        .sliderRange(0, 1)
        .visible(() -> fillMode.get() == ColorMode.Rgb)
        .build()
    );

    // Border

    private final Setting<Boolean> border = sgBorder.add(new BoolSetting.Builder()
        .name("border")
        .description("A thin border around each highlighted face, in its own colour.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Double> borderWidth = sgBorder.add(new DoubleSetting.Builder()
        .name("border-width")
        .description("Border width in blocks (0.0625 = one pixel of a 16x texture).")
        .defaultValue(1.0 / 16.0)
        .range(0.005, 0.5)
        .sliderRange(0.01, 0.25)
        .decimalPlaces(3)
        .visible(border::get)
        .build()
    );

    private final Setting<SettingColor> borderColor = sgBorder.add(new ColorSetting.Builder()
        .name("border-color")
        .description("Border colour for lines without their own border colour.")
        .defaultValue(new SettingColor(255, 255, 255, 255))
        .visible(border::get)
        .build()
    );

    private final Setting<Boolean> borderRgb = sgBorder.add(new BoolSetting.Builder()
        .name("border-rgb")
        .description("Rainbow border (uses rgb-speed).")
        .defaultValue(false)
        .visible(border::get)
        .build()
    );

    private final Setting<Boolean> striped = sgBorder.add(new BoolSetting.Builder()
        .name("striped")
        .description("Alternate the border between border colour and stripe-color, like hazard tape.")
        .defaultValue(false)
        .visible(border::get)
        .build()
    );

    private final Setting<SettingColor> stripeColor = sgBorder.add(new ColorSetting.Builder()
        .name("stripe-color")
        .description("Second stripe colour.")
        .defaultValue(new SettingColor(0, 0, 0, 255))
        .visible(() -> border.get() && striped.get())
        .build()
    );

    private final Setting<Double> stripeLength = sgBorder.add(new DoubleSetting.Builder()
        .name("stripe-length")
        .description("Length of each stripe, in blocks.")
        .defaultValue(0.1)
        .range(0.02, 1)
        .sliderRange(0.05, 0.5)
        .visible(() -> border.get() && striped.get())
        .build()
    );

    private final Setting<Double> stripeSpeed = sgBorder.add(new DoubleSetting.Builder()
        .name("stripe-speed")
        .description("How fast the stripes run around the border, in blocks per second. 0 = still.")
        .defaultValue(1)
        .range(0, 10)
        .sliderRange(0, 4)
        .visible(() -> border.get() && striped.get())
        .build()
    );

    public BlockHighlight() {
        super(ReachThroughAddon.CATEGORY, "block-highlight",
            "Colours the visible faces of chosen blocks near you, with colour cycle, rainbow and striped borders.");
    }

    // Patterns

    /** exact: 0 = any part of the id's path, 1 = the whole path ("stone"), 2 = the full id ("minecraft:stone"). */
    private record Pattern(String match, int exact, Color fill, Color border) {}

    private List<Pattern> parsed = List.of();
    private boolean rebuild = true;
    private final Map<Block, Pattern> blockCache = new HashMap<>();

    private void parse() {
        List<Pattern> out = new ArrayList<>();
        for (String line : patterns.get()) {
            String[] parts = line.trim().toLowerCase().split("\\s+");
            if (parts.length == 0 || parts[0].isEmpty()) continue;
            Color fill = parts.length > 1 ? parseColor(parts[1]) : null;
            Color brd = parts.length > 2 ? parseColor(parts[2]) : null;
            String m = parts[0];
            boolean whole = exactMatch.get() || m.startsWith("=");
            if (m.startsWith("=")) m = m.substring(1);
            if (m.isEmpty()) continue;
            out.add(new Pattern(m, m.contains(":") ? 2 : whole ? 1 : 0, fill, brd));
        }
        parsed = out;
        blockCache.clear();
        rebuild = false;
    }

    private Pattern patternFor(Block block) {
        return blockCache.computeIfAbsent(block, b -> {
            String id = BuiltInRegistries.BLOCK.getKey(b).toString();
            String path = BuiltInRegistries.BLOCK.getKey(b).getPath();
            for (Pattern p : parsed) {
                if (matches(p.exact(), p.match(), id, path)) return p;
            }
            return NONE;
        });
    }

    private static final Pattern NONE = new Pattern("", 0, null, null);

    /** Shared with .block: does a block (full id, path) match this pattern text? */
    public static boolean matches(int exact, String match, String id, String path) {
        return switch (exact) {
            case 2 -> id.equals(match);
            case 1 -> path.equals(match);
            default -> path.contains(match);
        };
    }

    /** How a pattern line's first word matches, with this module's exact-match setting. */
    public int exactness(String word) {
        boolean marked = word.startsWith("=");
        if (marked) word = word.substring(1);
        return word.contains(":") ? 2 : exactMatch.get() || marked ? 1 : 0;
    }

    private static final Map<String, Integer> NAMES = Map.ofEntries(
        Map.entry("black", 0x000000), Map.entry("dark_blue", 0x0000AA), Map.entry("dark_green", 0x00AA00), Map.entry("dark_aqua", 0x00AAAA),
        Map.entry("dark_red", 0xAA0000), Map.entry("dark_purple", 0xAA00AA), Map.entry("gold", 0xFFAA00), Map.entry("gray", 0xAAAAAA),
        Map.entry("dark_gray", 0x555555), Map.entry("dark_grey", 0x555555), Map.entry("grey", 0xAAAAAA), Map.entry("blue", 0x5555FF), Map.entry("green", 0x55FF55), Map.entry("lime", 0x55FF55),
        Map.entry("aqua", 0x55FFFF), Map.entry("cyan", 0x00FFFF), Map.entry("red", 0xFF5555), Map.entry("light_purple", 0xFF55FF),
        Map.entry("pink", 0xFF88CC), Map.entry("purple", 0xAA00FF), Map.entry("magenta", 0xFF00FF), Map.entry("yellow", 0xFFFF55),
        Map.entry("orange", 0xFF8800), Map.entry("white", 0xFFFFFF), Map.entry("brown", 0x8B5A2B)
    );

    /** #RRGGBB / #RRGGBBAA / name; alpha 0 means "use the fill/border setting's alpha". */
    public static boolean isColor(String s) {
        return parseColor(s.toLowerCase()) != null;
    }

    public static java.util.Set<String> colorNames() {
        return NAMES.keySet();
    }

    private static Color parseColor(String s) {
        Integer named = NAMES.get(s);
        if (named != null) return new Color((named >> 16) & 255, (named >> 8) & 255, named & 255, 0);
        if (s.startsWith("#")) s = s.substring(1);
        try {
            if (s.length() == 6) {
                int v = Integer.parseInt(s, 16);
                return new Color((v >> 16) & 255, (v >> 8) & 255, v & 255, 0);
            }
            if (s.length() == 8) {
                long v = Long.parseLong(s, 16);
                return new Color((int) (v >> 24) & 255, (int) (v >> 16) & 255, (int) (v >> 8) & 255, (int) v & 255);
            }
        } catch (NumberFormatException ignored) {
        }
        return null;
    }

    // Scan
    //
    // Cached per 16x16x16 section, the way Meteor's BlockESP caches per chunk: a section is read once (when it
    // first comes into range, or its chunk is (re)loaded) and block updates keep it right after that. There are no
    // timed rescans. A section whose palette can't contain any listed block is skipped without reading a block.

    /** One highlighted block: its box, which faces are exposed (bit per Direction ordinal), and its colour phase. */
    private record Hit(BlockPos pos, Block block, AABB box, int faces, Pattern pattern, double phase) {}

    /** Section key (SectionPos.asLong) -> the hits in it, by BlockPos.asLong. Only sections that were scanned. */
    private final Long2ObjectOpenHashMap<Long2ObjectOpenHashMap<Hit>> sections = new Long2ObjectOpenHashMap<>();
    /** What gets drawn: hits in range, nearest max-blocks of them. Rebuilt when the cache or your block changes. */
    private List<Hit> draw = List.of();
    private boolean drawDirty = true;
    private BlockPos lastCenter;
    private int lastRadius = -1;
    private boolean lastSquare;
    private Object lastLevel;

    /** Time spent scanning new sections per tick at most (the nearest one is always done). */
    private static final long SCAN_BUDGET_NS = 2_000_000L;

    @Override
    public void onActivate() {
        rebuild = true;
        clearCache();
    }

    @Override
    public void onDeactivate() {
        clearCache();
    }

    private void clearCache() {
        sections.clear();
        draw = List.of();
        drawDirty = true;
        lastCenter = null;
    }

    /** What to draw for this block, or null (not on the list, air, or fully buried). */
    private Hit evaluate(BlockPos p, BlockState st) {
        if (st.isAir()) return null;
        Pattern pat = patternFor(st.getBlock());
        if (pat == NONE) return null;
        int faces = 0;
        BlockPos.MutableBlockPos n = new BlockPos.MutableBlockPos();
        for (Direction d : DIRS) {
            n.setWithOffset(p, d);
            BlockState ns = mc.level.getBlockState(n);
            if (!ns.canOcclude() && ns.getBlock() != st.getBlock()) faces |= 1 << d.ordinal();
        }
        if (faces == 0) return null; // fully buried: nothing to see
        AABB box = new AABB(p);
        if (respectShape.get()) {
            VoxelShape shape = st.getShape(mc.level, p);
            if (!shape.isEmpty()) box = shape.bounds().move(p);
        }
        double phase = ((p.getX() * 73856093L ^ p.getY() * 19349663L ^ p.getZ() * 83492791L) & 1023) / 1024.0;
        return new Hit(p.immutable(), st.getBlock(), box, faces, pat, phase);
    }

    private static final Direction[] DIRS = Direction.values();

    private boolean inRange(BlockPos p, BlockPos c, int r) {
        int dx = p.getX() - c.getX(), dy = p.getY() - c.getY(), dz = p.getZ() - c.getZ();
        if (Math.abs(dx) > r || Math.abs(dy) > r || Math.abs(dz) > r) return false;
        return squareRadius.get() || dx * dx + dy * dy + dz * dz <= r * r;
    }

    /** Reads one section into the cache. False if its chunk isn't loaded (tried again later). */
    private boolean scanSection(int sx, int sy, int sz) {
        if (!mc.level.hasChunk(sx, sz)) return false;
        LevelChunk chunk = mc.level.getChunk(sx, sz);
        Long2ObjectOpenHashMap<Hit> map = new Long2ObjectOpenHashMap<>();
        LevelChunkSection sec = chunk.getSection(mc.level.getSectionIndexFromSectionY(sy));
        if (!sec.hasOnlyAir() && sec.maybeHas(st -> !st.isAir() && patternFor(st.getBlock()) != NONE)) {
            BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
            int bx = sx << 4, by = sy << 4, bz = sz << 4;
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        BlockState st = sec.getBlockState(x, y, z);
                        if (st.isAir() || patternFor(st.getBlock()) == NONE) continue;
                        p.set(bx + x, by + y, bz + z);
                        Hit h = evaluate(p, st);
                        if (h != null) map.put(p.asLong(), h);
                    }
                }
            }
        }
        sections.put(SectionPos.asLong(sx, sy, sz), map);
        return true;
    }

    /** A chunk arrived (or was resent): forget it and its 4 neighbours (their border faces depend on it). */
    @EventHandler
    private void onChunkData(ChunkDataEvent event) {
        if (mc.level == null) return;
        int cx = event.chunk().getPos().x(), cz = event.chunk().getPos().z();
        int[][] around = {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int sy = mc.level.getMinSectionY(); sy <= mc.level.getMaxSectionY(); sy++) {
            for (int[] o : around) {
                if (sections.remove(SectionPos.asLong(cx + o[0], sy, cz + o[1])) != null) drawDirty = true;
            }
        }
    }

    /** A block changed (mined, placed, server update): fix it and its 6 neighbours in the cache straight away. */
    @EventHandler
    private void onBlockUpdate(meteordevelopment.meteorclient.events.world.BlockUpdateEvent event) {
        if (mc.level == null || parsed.isEmpty()) return;
        update(event.pos);
        for (Direction d : DIRS) update(event.pos.relative(d));
    }

    private void update(BlockPos p) {
        Long2ObjectOpenHashMap<Hit> map = sections.get(SectionPos.asLong(p));
        if (map == null) return; // not scanned yet: it'll be read fresh
        Hit h = evaluate(p, mc.level.getBlockState(p));
        Hit old = h == null ? map.remove(p.asLong()) : map.put(p.asLong(), h);
        if (h != null || old != null) drawDirty = true;
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.player == null || mc.level == null) return;
        if (mc.level != lastLevel) { // new world or dimension
            lastLevel = mc.level;
            clearCache();
        }
        if (rebuild) {
            parse();
            clearCache();
        }
        if (parsed.isEmpty()) {
            if (!draw.isEmpty()) clearCache();
            return;
        }

        BlockPos c = mc.player.blockPosition();
        int r = radius.get();
        int csx = c.getX() >> 4, csy = c.getY() >> 4, csz = c.getZ() >> 4;
        int sr = (r >> 4) + 1;
        int minSy = mc.level.getMinSectionY(), maxSy = mc.level.getMaxSectionY();

        // Read sections that came into range, nearest first, within the time budget.
        long start = System.nanoTime();
        scan:
        for (int shell = 0; shell <= sr; shell++) {
            for (int dx = -shell; dx <= shell; dx++) {
                for (int dy = -shell; dy <= shell; dy++) {
                    for (int dz = -shell; dz <= shell; dz++) {
                        if (Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz))) != shell) continue;
                        int sy = csy + dy;
                        if (sy < minSy || sy > maxSy) continue;
                        if (!sectionInRange(csx + dx, sy, csz + dz, c, r)) continue;
                        if (sections.containsKey(SectionPos.asLong(csx + dx, sy, csz + dz))) continue;
                        if (scanSection(csx + dx, sy, csz + dz)) drawDirty = true;
                        if (System.nanoTime() - start > SCAN_BUDGET_NS) break scan;
                    }
                }
            }
        }

        boolean moved = !c.equals(lastCenter) || r != lastRadius || squareRadius.get() != lastSquare;
        if (moved) {
            // Forget sections well out of range (chunks you left), so the cache stays small.
            int keep = sr + 2;
            sections.keySet().removeIf((long k) -> Math.abs(SectionPos.x(k) - csx) > keep
                || Math.abs(SectionPos.y(k) - csy) > keep || Math.abs(SectionPos.z(k) - csz) > keep);
        }
        if (!moved && !drawDirty) return;
        lastCenter = c;
        lastRadius = r;
        lastSquare = squareRadius.get();
        drawDirty = false;

        List<Hit> out = new ArrayList<>();
        for (Long2ObjectOpenHashMap<Hit> map : sections.values()) {
            for (Hit h : map.values()) if (inRange(h.pos(), c, r)) out.add(h);
        }
        int max = maxBlocks.get();
        if (out.size() > max) { // keep the nearest
            out.sort(java.util.Comparator.comparingDouble(h -> h.pos().distSqr(c)));
            out = new ArrayList<>(out.subList(0, max));
        }
        draw = out;
    }

    /** Whether any part of this section can be within the radius. */
    private boolean sectionInRange(int sx, int sy, int sz, BlockPos c, int r) {
        int nx = Math.clamp(c.getX(), sx << 4, (sx << 4) + 15);
        int ny = Math.clamp(c.getY(), sy << 4, (sy << 4) + 15);
        int nz = Math.clamp(c.getZ(), sz << 4, (sz << 4) + 15);
        int dx = nx - c.getX(), dy = ny - c.getY(), dz = nz - c.getZ();
        if (Math.abs(dx) > r || Math.abs(dy) > r || Math.abs(dz) > r) return false;
        return squareRadius.get() || dx * dx + dy * dy + dz * dz <= r * r;
    }

    // Render

    /** Flat colours don't change during a frame: worked out once per line, not once per block. */
    private final java.util.IdentityHashMap<Pattern, Color> frameFill = new java.util.IdentityHashMap<>();
    private final java.util.IdentityHashMap<Pattern, Color> frameBorder = new java.util.IdentityHashMap<>();

    @EventHandler
    private void onRender(Render3DEvent event) {
        List<Hit> list = draw;
        if (list.isEmpty() || mc.level == null) return;
        // Depth-tested renderer: hidden behind terrain like a normal object. Never drawn through walls.
        Renderer3D r = event.depthRenderer != null ? event.depthRenderer : event.renderer;
        double t = System.nanoTime() / 1e9;
        double off = faceOffset.get();
        var cam = mc.gameRenderer.mainCamera();
        net.minecraft.world.phys.Vec3 cp = cam.position();
        double cx = cp.x, cy = cp.y, cz = cp.z;
        var fwd = cam.forwardVector();
        double fx = fwd.x(), fy = fwd.y(), fz = fwd.z();
        boolean flatFill = fillMode.get() == ColorMode.Flat;
        boolean flatBorder = !borderRgb.get();
        boolean doBorder = border.get();
        frameFill.clear();
        frameBorder.clear();
        for (Hit h : list) {
            AABB b = h.box();
            // Behind the camera (by more than half a block's diagonal): can't be seen.
            double vx = (b.minX + b.maxX) * 0.5 - cx, vy = (b.minY + b.maxY) * 0.5 - cy, vz = (b.minZ + b.maxZ) * 0.5 - cz;
            if (vx * fx + vy * fy + vz * fz < -1) continue;
            b = b.inflate(off);
            // Only faces turned towards the camera: the far sides are hidden by the block itself.
            int faces = h.faces();
            if (cx <= b.maxX) faces &= ~(1 << Direction.EAST.ordinal());
            if (cx >= b.minX) faces &= ~(1 << Direction.WEST.ordinal());
            if (cy <= b.maxY) faces &= ~(1 << Direction.UP.ordinal());
            if (cy >= b.minY) faces &= ~(1 << Direction.DOWN.ordinal());
            if (cz <= b.maxZ) faces &= ~(1 << Direction.SOUTH.ordinal());
            if (cz >= b.minZ) faces &= ~(1 << Direction.NORTH.ordinal());
            if (faces == 0) continue;
            Pattern pat = h.pattern();
            Color fill = flatFill ? frameFill.computeIfAbsent(pat, p -> fill(p, 0, t)) : fill(pat, h.phase(), t);
            Color brd = !doBorder ? null : flatBorder ? frameBorder.computeIfAbsent(pat, p -> borderColorFor(p, 0, t)) : borderColorFor(pat, h.phase(), t);
            fill = com.sacdj.reachthrough.OverlayColors.adjust(h.pos(), "block-highlight", fill);
            if (brd != null) brd = com.sacdj.reachthrough.OverlayColors.adjust(h.pos(), "block-highlight", brd);
            for (Direction d : DIRS) {
                if ((faces & (1 << d.ordinal())) != 0) face(r, b, d, fill, brd, t);
            }
        }
    }

    private Color fill(Pattern p, double phase, double t) {
        int alpha = p.fill() != null && p.fill().a != 0 ? p.fill().a : fillColor.get().a;
        return switch (fillMode.get()) {
            case Flat -> p.fill() != null ? new Color(p.fill().r, p.fill().g, p.fill().b, alpha) : fillColor.get();
            case ColorCycle -> cycle(cycleColors.get(), t / cycleSeconds.get() + phase * cycleColors.get().size(), alpha);
            case Rgb -> rainbow(t * rgbSpeed.get() + phase, alpha);
        };
    }

    private Color borderColorFor(Pattern p, double phase, double t) {
        int alpha = p.border() != null && p.border().a != 0 ? p.border().a : borderColor.get().a;
        if (borderRgb.get()) return rainbow(t * rgbSpeed.get() + phase + 0.5, alpha);
        if (p.border() != null) return new Color(p.border().r, p.border().g, p.border().b, alpha);
        return borderColor.get();
    }

    private static Color cycle(List<SettingColor> cols, double pos, int alpha) {
        if (cols.isEmpty()) return new Color(255, 255, 255, alpha);
        int n = cols.size();
        double p = ((pos % n) + n) % n;
        int i = (int) p;
        double f = p - i;
        Color a = cols.get(i % n), b = cols.get((i + 1) % n);
        return new Color((int) (a.r + (b.r - a.r) * f), (int) (a.g + (b.g - a.g) * f), (int) (a.b + (b.b - a.b) * f), alpha);
    }

    private static Color rainbow(double hue, int alpha) {
        int rgb = java.awt.Color.HSBtoRGB((float) (hue - Math.floor(hue)), 0.85f, 1f);
        return new Color((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255, alpha);
    }

    /**
     * One face: the fill quad, then (optionally) a border strip along each edge. Points are written in face
     * coordinates (u, v across the face, w = the face plane) and mapped back to the world.
     */
    private void face(Renderer3D r, AABB b, Direction d, Color fill, Color brd, double t) {
        int axis = d.getAxis().ordinal(); // 0 x, 1 y, 2 z
        double w = d.getAxisDirection() == Direction.AxisDirection.POSITIVE ? max(b, axis) : min(b, axis);
        int ua = axis == 0 ? 2 : 0, va = axis == 1 ? 2 : 1;
        double u1 = min(b, ua), u2 = max(b, ua), v1 = min(b, va), v2 = max(b, va);

        if (brd == null) {
            quad(r, axis, ua, va, w, u1, v1, u2, v2, fill);
            return;
        }
        double bw = Math.min(borderWidth.get(), Math.min(u2 - u1, v2 - v1) / 2);
        quad(r, axis, ua, va, w, u1 + bw, v1 + bw, u2 - bw, v2 - bw, fill);
        // Edges run around the face in order, so stripes flow continuously round the corner.
        double perim = 0;
        perim = strip(r, axis, ua, va, w, u1, v1, u2, v1 + bw, true, perim, brd, t);      // bottom edge, along u
        perim = strip(r, axis, ua, va, w, u2 - bw, v1 + bw, u2, v2 - bw, false, perim, brd, t); // right edge, along v
        perim = strip(r, axis, ua, va, w, u1, v2 - bw, u2, v2, true, perim, brd, t);      // top edge
        strip(r, axis, ua, va, w, u1, v1 + bw, u1 + bw, v2 - bw, false, perim, brd, t);   // left edge
    }

    /** A border strip; striped = split into alternating segments that scroll with time. Returns the running length. */
    private double strip(Renderer3D r, int axis, int ua, int va, double w, double a1, double b1, double a2, double b2,
                         boolean alongU, double start, Color brd, double t) {
        double len = alongU ? a2 - a1 : b2 - b1;
        if (!striped.get()) {
            quad(r, axis, ua, va, w, a1, b1, a2, b2, brd);
            return start + len;
        }
        double seg = stripeLength.get();
        double shift = t * stripeSpeed.get();
        double s = 0;
        while (s < len - 1e-6) {
            double global = start + s + shift;
            double next = Math.min(len, s + (seg - (((global % seg) + seg) % seg)));
            if (next - s < 1e-6) next = Math.min(len, s + seg);
            boolean first = ((long) Math.floor(global / seg) & 1) == 0;
            Color col = first ? brd : stripeColor.get();
            if (alongU) quad(r, axis, ua, va, w, a1 + s, b1, a1 + next, b2, col);
            else quad(r, axis, ua, va, w, a1, b1 + s, a2, b1 + next, col);
            s = next;
        }
        return start + len;
    }

    private static void quad(Renderer3D r, int axis, int ua, int va, double w, double u1, double v1, double u2, double v2, Color c) {
        // Corners (u1,v1) (u2,v1) (u2,v2) (u1,v2) on the plane axis = w.
        switch (axis) {
            case 0 -> r.quad(w, v1, u1, w, v1, u2, w, v2, u2, w, v2, u1, c);        // u = z, v = y
            case 1 -> r.quad(u1, w, v1, u2, w, v1, u2, w, v2, u1, w, v2, c);        // u = x, v = z
            default -> r.quad(u1, v1, w, u2, v1, w, u2, v2, w, u1, v2, w, c);       // u = x, v = y
        }
    }

    private static double min(AABB b, int axis) {
        return axis == 0 ? b.minX : axis == 1 ? b.minY : b.minZ;
    }

    private static double max(AABB b, int axis) {
        return axis == 0 ? b.maxX : axis == 1 ? b.maxY : b.maxZ;
    }

    // Used by the .block command.

    public List<String> lines() {
        return new ArrayList<>(patterns.get());
    }

    public void setLines(List<String> lines) {
        patterns.set(new ArrayList<>(lines));
        rebuild = true;
        meteordevelopment.meteorclient.systems.Systems.save();
    }

    @Override
    public String getInfoString() {
        return Integer.toString(draw.size());
    }
}
