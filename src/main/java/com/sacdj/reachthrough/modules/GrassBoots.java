package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.ReachThroughAddon;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.List;

/**
 * Grass Boots visualizer: the grid of blocks under you that the boots affect, coloured by what each block is:
 * grass (green), dirt (brown), or something the boots don't touch (grey).
 */
@Works(Works.Where.MiningMasters)
public class GrassBoots extends Module {
    public enum GridMode { Centered, Aligned }

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgRender = settings.createGroup("Render");

    private final Setting<Integer> size = sgGeneral.add(new IntSetting.Builder()
        .name("grid-size")
        .description("Width of the square the boots affect (3 = 3x3).")
        .defaultValue(3)
        .range(1, 15)
        .sliderRange(1, 9)
        .build()
    );

    private final Setting<GridMode> gridMode = sgGeneral.add(new EnumSetting.Builder<GridMode>()
        .name("grid-mode")
        .description("Centered = the square is centred on the block you stand on and moves with you. Aligned = fixed squares on the ground (like chunks): you affect the whole square you're standing in.")
        .defaultValue(GridMode.Centered)
        .build()
    );

    private final Setting<Boolean> onlyWearing = sgGeneral.add(new BoolSetting.Builder()
        .name("only-when-wearing")
        .description("Only show it while your boots' name contains boots-name.")
        .defaultValue(true)
        .build()
    );

    private final Setting<String> bootsName = sgGeneral.add(new StringSetting.Builder()
        .name("boots-name")
        .description("Text in the boots' name (case doesn't matter).")
        .defaultValue("Grass Boots")
        .visible(onlyWearing::get)
        .build()
    );

    private final Setting<List<Block>> grassBlocks = sgGeneral.add(new BlockListSetting.Builder()
        .name("grass-blocks")
        .description("Blocks shown as grass.")
        .defaultValue(Blocks.GRASS_BLOCK)
        .build()
    );

    private final Setting<List<Block>> dirtBlocks = sgGeneral.add(new BlockListSetting.Builder()
        .name("dirt-blocks")
        .description("Blocks shown as dirt (what the boots turn into grass).")
        .defaultValue(Blocks.DIRT)
        .build()
    );

    private final Setting<Boolean> showUnaffected = sgRender.add(new BoolSetting.Builder()
        .name("show-unaffected")
        .description("Also mark grid blocks that are neither grass nor dirt.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> skipAir = sgRender.add(new BoolSetting.Builder()
        .name("skip-air")
        .description("Don't mark empty (air) spots in the grid.")
        .defaultValue(true)
        .visible(showUnaffected::get)
        .build()
    );

    private final Setting<Boolean> outlineGrid = sgRender.add(new BoolSetting.Builder()
        .name("grid-outline")
        .description("Draw one outline around the whole affected square.")
        .defaultValue(true)
        .build()
    );

    private final Setting<ShapeMode> shapeMode = sgRender.add(new EnumSetting.Builder<ShapeMode>()
        .name("shape-mode")
        .defaultValue(ShapeMode.Both)
        .build()
    );

    private final Setting<Boolean> topOnly = sgRender.add(new BoolSetting.Builder()
        .name("top-face-only")
        .description("Draw just a thin layer on top of each block instead of the whole block.")
        .defaultValue(true)
        .build()
    );

    private final Setting<SettingColor> grassColor = sgRender.add(new ColorSetting.Builder()
        .name("grass-color")
        .defaultValue(new SettingColor(70, 220, 70, 70))
        .build()
    );

    private final Setting<SettingColor> dirtColor = sgRender.add(new ColorSetting.Builder()
        .name("dirt-color")
        .defaultValue(new SettingColor(160, 100, 50, 90))
        .build()
    );

    private final Setting<SettingColor> otherColor = sgRender.add(new ColorSetting.Builder()
        .name("unaffected-color")
        .defaultValue(new SettingColor(150, 150, 150, 50))
        .visible(showUnaffected::get)
        .build()
    );

    private final Setting<SettingColor> gridColor = sgRender.add(new ColorSetting.Builder()
        .name("grid-color")
        .defaultValue(new SettingColor(255, 255, 255, 160))
        .visible(outlineGrid::get)
        .build()
    );

    private int grass, dirt, other;

    public GrassBoots() {
        super(ReachThroughAddon.CATEGORY, "grass-boots", "Shows the 3x3 under you that Grass Boots affect: which blocks are grass, dirt, or unaffected.");
    }

    private boolean wearing() {
        if (!onlyWearing.get()) return true;
        if (mc.player == null) return false;
        String n = mc.player.getItemBySlot(EquipmentSlot.FEET).getHoverName().getString().toLowerCase();
        return !bootsName.get().isBlank() && n.contains(bootsName.get().trim().toLowerCase());
    }

    /** The block you stand on (the one under your feet, even on slabs/edges). */
    private BlockPos ground() {
        return BlockPos.containing(mc.player.getX(), mc.player.getY() - 0.01, mc.player.getZ());
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        grass = dirt = other = 0;
        if (mc.player == null || mc.level == null || !wearing()) return;
        BlockPos g = ground();
        int n = size.get();
        int x0, z0;
        if (gridMode.get() == GridMode.Aligned) {
            x0 = Math.floorDiv(g.getX(), n) * n;
            z0 = Math.floorDiv(g.getZ(), n) * n;
        } else {
            x0 = g.getX() - (n - 1) / 2;
            z0 = g.getZ() - (n - 1) / 2;
        }
        int y = g.getY();
        double top = topOnly.get() ? 0.06 : 1.0;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int dx = 0; dx < n; dx++) {
            for (int dz = 0; dz < n; dz++) {
                p.set(x0 + dx, y, z0 + dz);
                BlockState s = mc.level.getBlockState(p);
                Block b = s.getBlock();
                SettingColor c;
                if (grassBlocks.get().contains(b)) { c = grassColor.get(); grass++; }
                else if (dirtBlocks.get().contains(b)) { c = dirtColor.get(); dirt++; }
                else {
                    other++;
                    if (!showUnaffected.get() || (skipAir.get() && s.isAir())) continue;
                    c = otherColor.get();
                }
                double bottom = topOnly.get() ? 1.0 : 0.0;
                AABB box = new AABB(p.getX() + 0.02, y + bottom + 0.005, p.getZ() + 0.02, p.getX() + 0.98, y + (topOnly.get() ? 1.0 + top : 1.005), p.getZ() + 0.98);
                SettingColor line = new SettingColor(c.r, c.g, c.b, Math.min(255, c.a * 3));
                event.renderer.box(box, com.sacdj.reachthrough.OverlayColors.adjust(p, "grass-boots", c), com.sacdj.reachthrough.OverlayColors.adjust(p, "grass-boots", line), shapeMode.get(), 0);
            }
        }
        if (outlineGrid.get()) {
            AABB all = new AABB(x0, y + 1.0, z0, x0 + n, y + 1.0 + 0.02, z0 + n);
            event.renderer.box(all, gridColor.get(), gridColor.get(), ShapeMode.Lines, 0);
        }
    }

    @Override
    public String getInfoString() {
        return mc.player == null || !wearing() ? null : dirt + " dirt / " + grass + " grass";
    }
}
