package com.sacdj.reachthrough;

import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.render.BreakIndicators;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.BlockDestructionProgress;

import java.util.SortedSet;
import java.util.TreeSet;

/**
 * Adds "only-self" to Asteroid's Break Indicators: only blocks you are breaking are drawn, not other players'.
 * On DiamondFire your own breaking arrives with a NEW random id for every block (not your entity id), while other
 * players' breaking uses their entity ids. So "mine" is decided per break id: an id whose packets land on a block
 * you are attacking (the block under your crosshair, or one the client itself is breaking) is yours; ids that
 * belong to another player entity never are.
 */
public final class BreakIndicatorsNoEsp {
    private static Setting<Boolean> onlySelf;
    private static Setting<Boolean> onTop;
    private static Setting<Source> source;
    /** Where the drawn progress of the block you are mining comes from. */
    public enum Source { DiamondFireBar, BreakStage }
    private static BreakIndicators module;
    /** True while the late listener is calling Asteroid's draw, so the HEAD cancel lets it through. */
    public static boolean drawingLate;

    /** Blocks you hit through the client's own breaking (pos -> time). */
    private static final Long2LongOpenHashMap HITS = new Long2LongOpenHashMap();
    private static final long KEEP_MS = 1500;
    /** Break ids seen on a block you were attacking (id -> last seen). One per block on DiamondFire. */
    private static final Int2LongOpenHashMap MINE = new Int2LongOpenHashMap();
    private static final long MINE_KEEP_MS = 30_000;
    private static long attackUntil;

    private BreakIndicatorsNoEsp() {}

    public static void install() {
        BreakIndicators bi = Modules.get().get(BreakIndicators.class);
        if (bi == null) return;
        module = bi;
        onlySelf = bi.settings.getDefaultGroup().add(new BoolSetting.Builder()
            .name("only-self")
            .description("Only show blocks you are breaking, not blocks other players are breaking. (On servers with their own breaking, like DiamondFire, a break counts as yours when it lands on the block you are attacking.)")
            .defaultValue(true)
            .build()
        );
        onTop = bi.settings.getDefaultGroup().add(new BoolSetting.Builder()
            .name("on-top")
            .description("Draw the break boxes after every other box (Block Highlight, Mine Area, Line Guard...), so they are never painted over.")
            .defaultValue(true)
            .build()
        );
        source = bi.settings.getDefaultGroup().add(new meteordevelopment.meteorclient.settings.EnumSetting.Builder<Source>()
            .name("progress-source")
            .description("DiamondFireBar: the block you are mining follows DiamondFire's own break bar above the hotbar (falls back to the crack stage when that bar isn't showing). BreakStage: the vanilla crack stage only.")
            .defaultValue(Source.DiamondFireBar)
            .build()
        );
        meteordevelopment.meteorclient.MeteorClient.EVENT_BUS.subscribe(new LateDraw());
    }

    /** Lowest-priority render listener: runs after every module, so the break boxes go on top. */
    public static final class LateDraw {
        @meteordevelopment.orbit.EventHandler(priority = meteordevelopment.orbit.EventPriority.LOWEST - 100)
        public void onRender(meteordevelopment.meteorclient.events.render.Render3DEvent event) {
            if (!onTop() || module == null || !module.isActive()) return;
            drawingLate = true;
            try { ((com.sacdj.reachthrough.mixin.BreakIndicatorsInvoker) module).reachthrough$renderNormal(event); }
            finally { drawingLate = false; }
        }
    }

    public static boolean onTop() {
        return onTop != null && onTop.get();
    }

    public static boolean on() {
        return onlySelf != null && onlySelf.get();
    }

    public static void hit(BlockPos pos) {
        HITS.put(pos.asLong(), System.currentTimeMillis());
    }

    /** Called every tick. */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options != null && mc.options.keyAttack.isDown()) attackUntil = System.currentTimeMillis() + 600;
    }

    public static void onWorldChange() {
        DfBreakBar.reset();
        lastOwnAt = 0;
        MINE.clear();
        HITS.clear();
    }

    /** True if this id is another player's entity (their own breaking), never yours. */
    private static boolean otherPlayer(Minecraft mc, int id) {
        if (mc.level == null || mc.player == null || id == mc.player.getId()) return false;
        return mc.level.getEntity(id) instanceof net.minecraft.world.entity.player.Player;
    }

    /** Every block-break packet from the server. */
    public static void onPacket(int id, BlockPos pos) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || otherPlayer(mc, id)) return;
        long now = System.currentTimeMillis();
        if (MINE.containsKey(id)) { MINE.put(id, now); ownPacket(pos, now); return; }
        if (now > attackUntil) return;
        boolean aimed = mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult bh
            && bh.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK && bh.getBlockPos().equals(pos);
        Long hit = HITS.get(pos.asLong());
        if (aimed || (HITS.containsKey(pos.asLong()) && now - hit <= KEEP_MS)) { MINE.put(id, now); ownPacket(pos, now); }
    }

    // ---- DiamondFire break bar ----

    private static BlockPos lastOwnPos;
    private static long lastOwnAt;
    /** Whether the DF target block was drawn during the current renderNormal. */
    private static boolean targetDrawn;
    private static BlockPos target;

    private static void ownPacket(BlockPos pos, long now) {
        lastOwnPos = pos.immutable();
        lastOwnAt = now;
    }

    private static boolean dfMode() {
        return source != null && source.get() == Source.DiamondFireBar && DfBreakBar.active();
    }

    /** The block DiamondFire's bar is about: the one the client is breaking, your latest break packet, or the crosshair block. */
    private static BlockPos dfTarget(Minecraft mc) {
        if (mc.gameMode instanceof meteordevelopment.meteorclient.mixin.MultiPlayerGameModeAccessor acc
            && mc.gameMode.isDestroying() && acc.meteor$getCurrentBreakingBlockPos() != null) return acc.meteor$getCurrentBreakingBlockPos();
        if (lastOwnPos != null && System.currentTimeMillis() - lastOwnAt <= 1000) return lastOwnPos;
        if (mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult bh && bh.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK) return bh.getBlockPos();
        return null;
    }

    /** HEAD of renderNormal. */
    public static void beginRender() {
        targetDrawn = false;
        target = dfMode() ? dfTarget(Minecraft.getInstance()) : null;
    }

    /** Every renderBlock call of renderNormal: the target block gets DiamondFire's progress instead. */
    public static void renderBlock(BreakIndicators bi, meteordevelopment.meteorclient.events.render.Render3DEvent event,
                                   net.minecraft.world.phys.AABB box, BlockPos pos, double shrink, double progress) {
        if (target != null && target.equals(pos)) {
            if (targetDrawn) return;
            targetDrawn = true;
            double p = DfBreakBar.progress();
            if (p <= 0) return;
            shrink = 1 - p;
            progress = p;
        }
        ((com.sacdj.reachthrough.mixin.BreakIndicatorsInvoker) bi).reachthrough$renderBlock(event, box, pos, shrink, progress);
    }

    /** RETURN of renderNormal: draw the target even when no crack stage arrived for it. */
    public static void endRender(BreakIndicators bi, meteordevelopment.meteorclient.events.render.Render3DEvent event) {
        if (target == null || targetDrawn) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        net.minecraft.world.phys.shapes.VoxelShape shape = mc.level.getBlockState(target).getShape(mc.level, target);
        if (shape == null || shape.isEmpty()) return;
        renderBlock(bi, event, shape.bounds(), target, 1, 0);
    }

    /** The level's destruction map with only your own entries. */
    public static Long2ObjectMap<SortedSet<BlockDestructionProgress>> ownOnly(Long2ObjectMap<SortedSet<BlockDestructionProgress>> all) {
        long now = System.currentTimeMillis();
        HITS.long2LongEntrySet().removeIf(e -> now - e.getLongValue() > KEEP_MS);
        MINE.int2LongEntrySet().removeIf(e -> now - e.getLongValue() > MINE_KEEP_MS);
        Minecraft mc = Minecraft.getInstance();
        int me = mc.player != null ? mc.player.getId() : Integer.MIN_VALUE;
        Long2ObjectOpenHashMap<SortedSet<BlockDestructionProgress>> out = new Long2ObjectOpenHashMap<>();
        for (Long2ObjectMap.Entry<SortedSet<BlockDestructionProgress>> e : all.long2ObjectEntrySet()) {
            if (HITS.containsKey(e.getLongKey())) { out.put(e.getLongKey(), e.getValue()); continue; }
            TreeSet<BlockDestructionProgress> mine = new TreeSet<>();
            for (BlockDestructionProgress p : e.getValue()) if (p.getId() == me || MINE.containsKey(p.getId())) mine.add(p);
            if (!mine.isEmpty()) out.put(e.getLongKey(), mine);
        }
        return out;
    }
}
