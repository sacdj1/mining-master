package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.ReachThroughAddon;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.renderer.Renderer3D;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.BlockListSetting;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.ColorSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.StringSetting;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.Locale;

/**
 * Snow Boots: the 3x3 around you where the boots put snow layers, on top of the blocks you walk on. Cells that already
 * have snow are marked, so you can see where walking adds nothing.
 */
@Works(Works.Where.MiningMasters)
public class SnowBoots extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgSnow = settings.createGroup("Existing Snow");
    private final SettingGroup sgRender = settings.createGroup("Render");

    // General

    private final Setting<Integer> size = sgGeneral.add(new IntSetting.Builder()
        .name("size")
        .description("Width of the square the boots cover (3 = 3x3), centred on the block you stand on.")
        .defaultValue(3)
        .range(1, 9)
        .sliderRange(1, 7)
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
        .defaultValue("Snow Boots")
        .visible(onlyWearing::get)
        .build()
    );

    private final Setting<Boolean> showBlocked = sgGeneral.add(new BoolSetting.Builder()
        .name("show-blocked")
        .description("Also mark cells where no layer can go (no solid ground, or something in the way).")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> onTop = sgGeneral.add(new BoolSetting.Builder()
        .name("draw-on-top")
        .description("Draw over blocks. Off = hidden behind blocks like a normal object.")
        .defaultValue(false)
        .visible(() -> !com.sacdj.reachthrough.NoEsp.forced())
        .build()
    );

    // Existing snow

    private final Setting<Boolean> showSnow = sgSnow.add(new BoolSetting.Builder()
        .name("show-existing-snow")
        .description("Mark the cells that already have snow, so you can see where walking adds nothing.")
        .defaultValue(true)
        .build()
    );

    private final Setting<List<Block>> snowBlocks = sgSnow.add(new BlockListSetting.Builder()
        .name("snow-blocks")
        .description("Blocks in a cell that count as snow already there (snow layers by default).")
        .defaultValue(Blocks.SNOW)
        .visible(showSnow::get)
        .build()
    );

    // Render

    private final Setting<ShapeMode> shapeMode = sgRender.add(new EnumSetting.Builder<ShapeMode>()
        .name("shape-mode")
        .defaultValue(ShapeMode.Both)
        .build()
    );

    private final Setting<SettingColor> sideColor = sgRender.add(new ColorSetting.Builder()
        .name("side-color")
        .defaultValue(new SettingColor(235, 245, 255, 45))
        .build()
    );

    private final Setting<SettingColor> lineColor = sgRender.add(new ColorSetting.Builder()
        .name("line-color")
        .defaultValue(new SettingColor(150, 210, 255, 255))
        .build()
    );

    private final Setting<SettingColor> snowSideColor = sgRender.add(new ColorSetting.Builder()
        .name("snow-side-color")
        .defaultValue(new SettingColor(255, 80, 80, 50))
        .visible(showSnow::get)
        .build()
    );

    private final Setting<SettingColor> snowLineColor = sgRender.add(new ColorSetting.Builder()
        .name("snow-line-color")
        .defaultValue(new SettingColor(255, 80, 80, 255))
        .visible(showSnow::get)
        .build()
    );

    private final Setting<SettingColor> blockedColor = sgRender.add(new ColorSetting.Builder()
        .name("blocked-color")
        .defaultValue(new SettingColor(150, 150, 150, 160))
        .visible(showBlocked::get)
        .build()
    );

    private final Setting<Double> faceOffset = sgRender.add(new DoubleSetting.Builder()
        .name("face-offset")
        .description("How far the box sits off the ground and the snow's surface, so its faces don't flicker against them (z-fighting) when drawn behind blocks.")
        .defaultValue(0.004)
        .min(0)
        .sliderRange(0, 0.03)
        .decimalPlaces(3)
        .build()
    );

    public SnowBoots() {
        super(ReachThroughAddon.CATEGORY, "snow-boots",
            "While you wear Snow Boots, shows the 3x3 around you where they put snow layers, and where there's snow already. Only on the Mining Masters plot.");
    }

    /** Only on the Mining Masters plot. */
    protected boolean allowed() {
        return com.sacdj.reachthrough.ServerInfo.onPlot();
    }

    private boolean wearing() {
        if (!onlyWearing.get()) return true;
        String n = mc.player.getItemBySlot(EquipmentSlot.FEET).getHoverName().getString().toLowerCase(Locale.ROOT);
        return !bootsName.get().isBlank() && n.contains(bootsName.get().trim().toLowerCase(Locale.ROOT));
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (mc.player == null || mc.level == null || !allowed() || !wearing()) return;
        Renderer3D r = onTop.get() && !com.sacdj.reachthrough.NoEsp.forced() || event.depthRenderer == null ? event.renderer : event.depthRenderer;

        // The cell your feet are in (a snow layer you stand on counts as that cell).
        BlockPos feet = BlockPos.containing(mc.player.getX(), mc.player.getY() + 0.01, mc.player.getZ());
        int half = (size.get() - 1) / 2, extra = (size.get() - 1) % 2;
        for (int a = -half; a <= half + extra; a++) {
            for (int b = -half; b <= half + extra; b++) {
                cell(r, feet.offset(a, 0, b));
            }
        }
    }

    private void cell(Renderer3D r, BlockPos col) {
        // Find the ground in this column near your height: the layer goes in the first open cell above solid ground.
        BlockPos pos = null;
        for (int dy = 1; dy >= -2; dy--) {
            BlockPos p = col.offset(0, dy, 0);
            BlockState here = mc.level.getBlockState(p), below = mc.level.getBlockState(p.below());
            boolean open = here.isAir() || here.getBlock() instanceof SnowLayerBlock || here.canBeReplaced();
            if (open && below.isFaceSturdy(mc.level, p.below(), Direction.UP)) { pos = p; break; }
        }
        if (pos == null) {
            if (showBlocked.get()) r.box(col, blockedColor.get(), blockedColor.get(), ShapeMode.Lines, 0);
            return;
        }
        BlockState here = mc.level.getBlockState(pos);
        boolean snow = showSnow.get() && snowBlocks.get().contains(here.getBlock());
        double h = here.getBlock() instanceof SnowLayerBlock ? here.getValue(SnowLayerBlock.LAYERS) / 8.0 : 0.125;
        // lifted off the ground, the top just above the snow, the sides just outside: no face shares a plane with a block's
        double e = faceOffset.get();
        r.box(pos.getX() - e, pos.getY() + e, pos.getZ() - e, pos.getX() + 1 + e, pos.getY() + h + e, pos.getZ() + 1 + e,
            com.sacdj.reachthrough.OverlayColors.adjust(pos, "snow-boots", snow ? snowSideColor.get() : sideColor.get()),
            com.sacdj.reachthrough.OverlayColors.adjust(pos, "snow-boots", snow ? snowLineColor.get() : lineColor.get()), shapeMode.get(), 0);
    }
}
