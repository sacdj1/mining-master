package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.ReachThroughAddon;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.renderer.Renderer3D;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.BlockListSetting;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.ColorSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.entity.simulator.ProjectileEntitySimulator;
import meteordevelopment.meteorclient.utils.entity.simulator.SimulationStep;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.joml.Vector3d;

import java.util.List;

/**
 * Snowball: while you hold a snowball, shows where it would land and the area of snow blocks it makes there
 * (a flat 3x3 on Mining Masters, centred on the block it hits, whichever face it hits). Uses Asteroid's projectile simulator (same flight as the real snowball).
 */
@Works(Works.Where.MiningMasters)
public class Snowball extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgArea = settings.createGroup("Area");

    // General

    private final Setting<Boolean> showPath = sgGeneral.add(new BoolSetting.Builder()
        .name("show-path")
        .description("Draw the snowball's flight path.")
        .defaultValue(true)
        .build()
    );

    private final Setting<SettingColor> pathColor = sgGeneral.add(new ColorSetting.Builder()
        .name("path-color")
        .defaultValue(new SettingColor(200, 235, 255, 200))
        .visible(showPath::get)
        .build()
    );

    private final Setting<Boolean> onTop = sgGeneral.add(new BoolSetting.Builder()
        .name("draw-on-top")
        .description("Draw over blocks. Off = hidden behind blocks like a normal object.")
        .defaultValue(true)
        .visible(() -> !com.sacdj.reachthrough.NoEsp.forced())
        .build()
    );

    // Area

    private final Setting<Integer> size = sgArea.add(new IntSetting.Builder()
        .name("size")
        .description("Width of the snow area in blocks (3 = 3x3).")
        .defaultValue(3)
        .range(1, 9)
        .sliderRange(1, 7)
        .build()
    );

    private final Setting<ShapeMode> shapeMode = sgArea.add(new EnumSetting.Builder<ShapeMode>()
        .name("shape-mode")
        .defaultValue(ShapeMode.Both)
        .build()
    );

    private final Setting<SettingColor> sideColor = sgArea.add(new ColorSetting.Builder()
        .name("side-color")
        .defaultValue(new SettingColor(235, 245, 255, 45))
        .build()
    );

    private final Setting<SettingColor> lineColor = sgArea.add(new ColorSetting.Builder()
        .name("line-color")
        .defaultValue(new SettingColor(150, 210, 255, 255))
        .build()
    );

    private final Setting<Double> faceOffset = sgArea.add(new DoubleSetting.Builder()
        .name("face-offset")
        .description("How far the boxes sit outside the blocks, so their faces don't flicker against the blocks' own (z-fighting) when drawn behind blocks.")
        .defaultValue(0.004)
        .min(0)
        .sliderRange(0, 0.03)
        .decimalPlaces(3)
        .build()
    );

    private final Setting<SettingColor> centerColor = sgArea.add(new ColorSetting.Builder()
        .name("center-color")
        .description("Outline of the block the snowball actually hits.")
        .defaultValue(new SettingColor(255, 255, 255, 255))
        .build()
    );

    // Existing snow

    private final SettingGroup sgSnow = settings.createGroup("Existing Snow");

    private final Setting<Boolean> showSnow = sgSnow.add(new BoolSetting.Builder()
        .name("show-existing-snow")
        .description("Mark the blocks in the area that are already snow, so you can aim where a snowball isn't wasted.")
        .defaultValue(true)
        .build()
    );

    private final Setting<List<Block>> snowBlocks = sgSnow.add(new BlockListSetting.Builder()
        .name("snow-blocks")
        .description("Blocks that count as already snow.")
        .defaultValue(Blocks.SNOW_BLOCK, Blocks.POWDER_SNOW)
        .visible(showSnow::get)
        .build()
    );

    private final Setting<SettingColor> snowSideColor = sgSnow.add(new ColorSetting.Builder()
        .name("snow-side-color")
        .defaultValue(new SettingColor(255, 80, 80, 50))
        .visible(showSnow::get)
        .build()
    );

    private final Setting<SettingColor> snowLineColor = sgSnow.add(new ColorSetting.Builder()
        .name("snow-line-color")
        .defaultValue(new SettingColor(255, 80, 80, 255))
        .visible(showSnow::get)
        .build()
    );

    // Don't waste

    private final SettingGroup sgBlock = settings.createGroup("Don't Waste");

    public enum BlockWhen { AnySnow, AllSnow }

    private final Setting<Boolean> blockThrow = sgBlock.add(new BoolSetting.Builder()
        .name("block-throw-on-snow")
        .description("Don't let you throw the snowball when the highlighted area already has snow blocks (snow-blocks list) in it.")
        .defaultValue(true)
        .build()
    );

    private final Setting<BlockWhen> blockWhen = sgBlock.add(new EnumSetting.Builder<BlockWhen>()
        .name("block-when")
        .description("AnySnow: any block of the area is already snow. AllSnow: only when the whole area is snow already.")
        .defaultValue(BlockWhen.AnySnow)
        .visible(blockThrow::get)
        .build()
    );

    private final Setting<Boolean> sneakOverride = sgBlock.add(new BoolSetting.Builder()
        .name("sneak-to-throw-anyway")
        .description("Sneaking lets the snowball go even onto snow.")
        .defaultValue(true)
        .visible(blockThrow::get)
        .build()
    );

    /** The area under the last frame's aim: how many of its blocks are snow, how many blocks, when. */
    private int lastSnow, lastArea;
    private long lastAt, lastWarn;

    private final ProjectileEntitySimulator sim = new ProjectileEntitySimulator();

    public Snowball() {
        super(ReachThroughAddon.CATEGORY, "snowball",
            "While you hold a snowball, shows where it lands and the 3x3 of snow blocks it makes. Only on the Mining Masters plot.");
    }

    /** Only on the Mining Masters plot (a landing preview would be an unfair edge in PvP elsewhere). */
    protected boolean allowed() {
        return com.sacdj.reachthrough.ServerInfo.onPlot();
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (mc.player == null || mc.level == null || !allowed()) return;
        ItemStack stack = mc.player.getMainHandItem();
        if (!stack.is(Items.SNOWBALL)) stack = mc.player.getOffhandItem();
        if (!stack.is(Items.SNOWBALL)) return;
        if (!sim.set(mc.player, stack, 0, true, event.tickDelta)) return;

        Renderer3D r = onTop.get() && !com.sacdj.reachthrough.NoEsp.forced() || event.depthRenderer == null ? event.renderer : event.depthRenderer;
        BlockHitResult hit = null;
        Vector3d prev = new Vector3d(sim.pos);
        for (int i = 0; i < 400; i++) {
            SimulationStep step = sim.tick();
            if (showPath.get() && i > 0) r.line(prev.x, prev.y, prev.z, sim.pos.x, sim.pos.y, sim.pos.z, pathColor.get());
            prev.set(sim.pos);
            if (step.shouldStop) {
                if (step.hitResults != null) {
                    for (HitResult h : step.hitResults) {
                        if (h instanceof BlockHitResult b && b.getType() == HitResult.Type.BLOCK) { hit = b; break; }
                    }
                }
                break;
            }
            if (sim.pos.y < mc.level.getMinY() - 16) break;
        }
        if (hit == null) { lastAt = 0; return; }

        // Whichever face it hits, the block it hits is the middle of a flat layer at that block's height.
        BlockPos center = hit.getBlockPos();
        int half = (size.get() - 1) / 2, extra = (size.get() - 1) % 2; // even sizes lean to the positive side
        int snowCount = 0, area = 0;
        for (int a = -half; a <= half + extra; a++) {
            for (int b = -half; b <= half + extra; b++) {
                BlockPos p = center.offset(a, 0, b);
                boolean isSnow = snowBlocks.get().contains(mc.level.getBlockState(p).getBlock());
                area++;
                if (isSnow) snowCount++;
                boolean snow = showSnow.get() && isSnow;
                box(r, p, snow ? snowSideColor.get() : sideColor.get(), snow ? snowLineColor.get() : lineColor.get(), shapeMode.get());
            }
        }
        box(r, center, sideColor.get(), centerColor.get(), ShapeMode.Lines);
        lastSnow = snowCount;
        lastArea = area;
        lastAt = System.currentTimeMillis();
    }

    /** The block's box, a hair bigger than the block, so no face shares a plane with the block's own. */
    private void box(Renderer3D r, BlockPos p, SettingColor side, SettingColor line, ShapeMode mode) {
        double e = faceOffset.get();
        r.box(p.getX() - e, p.getY() - e, p.getZ() - e, p.getX() + 1 + e, p.getY() + 1 + e, p.getZ() + 1 + e,
            com.sacdj.reachthrough.OverlayColors.adjust(p, "snowball", side), com.sacdj.reachthrough.OverlayColors.adjust(p, "snowball", line), mode, 0);
    }

    @EventHandler
    private void onUse(meteordevelopment.meteorclient.events.entity.player.InteractItemEvent e) {
        if (!blockThrow.get() || mc.player == null || !allowed()) return;
        if (!mc.player.getItemInHand(e.hand).is(Items.SNOWBALL)) return;
        if (sneakOverride.get() && mc.player.isShiftKeyDown()) return;
        // the area drawn this very moment (rendering every frame); no fresh aim = nothing to judge, let it go
        if (System.currentTimeMillis() - lastAt > 250 || lastSnow == 0) return;
        if (blockWhen.get() == BlockWhen.AllSnow && lastSnow < lastArea) return;
        e.toReturn = net.minecraft.world.InteractionResult.FAIL;
        long now = System.currentTimeMillis();
        if (now - lastWarn > 1500) {
            lastWarn = now;
            com.sacdj.reachthrough.Notices.warn(this, "Not thrown: %d of the %d blocks there are already snow%s.", lastSnow, lastArea,
                sneakOverride.get() ? " (sneak to throw anyway)" : "");
        }
    }
}
