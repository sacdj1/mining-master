package com.sacdj.reachthrough.mixin;

import com.sacdj.reachthrough.modules.LayerGuard;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * - Layer Guard: left-clicking a guarded block does nothing at all, not even the arm swing. Servers/plots that
 *   mine on left-click (like many DiamondFire plots) would otherwise still break it.
 */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    @Shadow public HitResult hitResult;

    private boolean reachthrough$guardedTarget() {
        return hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
            && (com.sacdj.reachthrough.modules.FallPreventer.blocks(hit.getBlockPos(), true) | com.sacdj.reachthrough.modules.ShovelGuard.blocks(hit.getBlockPos(), true) | LayerGuard.blocksLeftClick(hit.getBlockPos()) | com.sacdj.reachthrough.modules.LineGuard.blocksLeftClick(hit.getBlockPos()) | com.sacdj.reachthrough.modules.BlockGuard.blocksLeftClick(hit.getBlockPos()) | com.sacdj.reachthrough.modules.BreakGuard.blocksLeftClick(hit.getBlockPos()));
    }

    @Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
    private void reachthrough$holdStartAttack(CallbackInfoReturnable<Boolean> cir) {
        HitResult body = com.sacdj.reachthrough.FreecamCollision.bodyTarget(); // Freecam: aim from your body, not the camera
        if (body != null) hitResult = body;
        if (hitResult instanceof BlockHitResult bh && bh.getType() == HitResult.Type.BLOCK) com.sacdj.reachthrough.BreakHooks.before(bh.getBlockPos());
        if (reachthrough$guardedTarget()) cir.setReturnValue(false);
    }

    @Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
    private void reachthrough$holdContinueAttack(boolean down, CallbackInfo ci) {
        HitResult body = com.sacdj.reachthrough.FreecamCollision.bodyTarget(); // Freecam: aim from your body, not the camera
        if (body != null) hitResult = body;
        if (down && hitResult instanceof BlockHitResult bh && bh.getType() == HitResult.Type.BLOCK) com.sacdj.reachthrough.BreakHooks.before(bh.getBlockPos());
        if (down && reachthrough$guardedTarget()) ci.cancel();
    }
}
