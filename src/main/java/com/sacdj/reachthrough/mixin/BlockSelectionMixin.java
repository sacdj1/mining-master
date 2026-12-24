package com.sacdj.reachthrough.mixin;

import com.sacdj.reachthrough.BlockSelectionThickness;
import com.sacdj.reachthrough.ThickBox;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.systems.modules.render.BlockSelection;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Block Selection with line-thickness above 0: the same drawing as Asteroid's (advanced, single-side, hide inside), thick lines. */
@Mixin(value = BlockSelection.class, remap = false)
public abstract class BlockSelectionMixin {
    @Shadow @Final private Setting<Boolean> advanced;
    @Shadow @Final private Setting<Boolean> oneSide;
    @Shadow @Final private Setting<ShapeMode> shapeMode;
    @Shadow @Final private Setting<SettingColor> sideColor;
    @Shadow @Final private Setting<SettingColor> lineColor;
    @Shadow @Final private Setting<Boolean> hideInside;

    @Inject(method = "onRender", at = @At("HEAD"), cancellable = true)
    private void reachthrough$thick(Render3DEvent event, CallbackInfo ci) {
        double t = BlockSelectionThickness.get();
        if (t <= 0) return; // stock drawing
        ci.cancel();
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK || mc.level == null) return;
        if (hideInside.get() && hit.isInside()) return;
        BlockPos pos = hit.getBlockPos();
        VoxelShape shape = mc.level.getBlockState(pos).getShape(mc.level, pos);
        if (shape.isEmpty()) return;
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        meteordevelopment.meteorclient.utils.render.color.Color side = com.sacdj.reachthrough.OverlayColors.adjust(pos, "block-selection", sideColor.get());
        meteordevelopment.meteorclient.utils.render.color.Color line = com.sacdj.reachthrough.OverlayColors.adjust(pos, "block-selection", lineColor.get());
        if (oneSide.get()) {
            AABB b = shape.bounds();
            ThickBox.face(event.renderer, x + b.minX, y + b.minY, z + b.minZ, x + b.maxX, y + b.maxY, z + b.maxZ, hit.getDirection(),
                side, line, shapeMode.get(), t);
        } else if (advanced.get()) {
            shape.forAllBoxes((x1, y1, z1, x2, y2, z2) -> ThickBox.box(event.renderer, x + x1, y + y1, z + z1, x + x2, y + y2, z + z2,
                side, line, shapeMode.get(), t));
        } else {
            AABB b = shape.bounds();
            ThickBox.box(event.renderer, x + b.minX, y + b.minY, z + b.minZ, x + b.maxX, y + b.maxY, z + b.maxZ,
                side, line, shapeMode.get(), t);
        }
    }
}
