package com.sacdj.reachthrough.mixin;

import com.sacdj.reachthrough.modules.LayerGuard;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MultiPlayerGameMode.class)
public abstract class MultiPlayerGameModeMixin {
    @Inject(method = "startDestroyBlock", at = @At("HEAD"), cancellable = true)
    private void reachthrough$layerGuardStart(BlockPos pos, Direction side, CallbackInfoReturnable<Boolean> cir) {
        com.sacdj.reachthrough.BreakHooks.before(pos);
        if (com.sacdj.reachthrough.modules.FallPreventer.blocks(pos, true) || LayerGuard.blocksBreaking(pos) || com.sacdj.reachthrough.modules.LineGuard.blocksBreaking(pos) || com.sacdj.reachthrough.modules.BlockGuard.blocksBreaking(pos) || com.sacdj.reachthrough.modules.BreakGuard.blocksBreaking(pos)) cir.setReturnValue(false);
        else com.sacdj.reachthrough.BreakIndicatorsNoEsp.hit(pos);
    }

    // Also covers creative mode, which breaks blocks here without going through startDestroyBlock.
    @Inject(method = "continueDestroyBlock", at = @At("HEAD"), cancellable = true)
    private void reachthrough$layerGuardContinue(BlockPos pos, Direction side, CallbackInfoReturnable<Boolean> cir) {
        com.sacdj.reachthrough.BreakHooks.before(pos);
        if (com.sacdj.reachthrough.modules.FallPreventer.blocks(pos, true) || LayerGuard.blocksBreaking(pos) || com.sacdj.reachthrough.modules.LineGuard.blocksBreaking(pos) || com.sacdj.reachthrough.modules.BlockGuard.blocksBreaking(pos) || com.sacdj.reachthrough.modules.BreakGuard.blocksBreaking(pos)) cir.setReturnValue(false);
        else com.sacdj.reachthrough.BreakIndicatorsNoEsp.hit(pos);
    }

    @Inject(method = "useItemOn", at = @At("HEAD"), cancellable = true)
    private void reachthrough$layerGuardInteract(LocalPlayer player, InteractionHand hand, BlockHitResult hit, CallbackInfoReturnable<InteractionResult> cir) {
        if ((LayerGuard.blocksInteract() || com.sacdj.reachthrough.modules.LineGuard.blocksInteract(hit.getBlockPos()) || com.sacdj.reachthrough.modules.BlockGuard.blocksInteract(hit.getBlockPos()))) cir.setReturnValue(InteractionResult.FAIL);
    }
}
