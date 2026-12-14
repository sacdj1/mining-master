package com.sacdj.reachthrough.mixin;

import com.sacdj.reachthrough.FreecamCollision;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Freecam Suffocate mode: the "inside a block" screen overlay follows the freecam camera, not your body. */
@Mixin(LevelExtractor.class)
public abstract class LevelExtractorMixin {
    @Inject(method = "getViewBlockingState", at = @At("HEAD"), cancellable = true)
    private static void reachthrough$freecamSuffocate(LocalPlayer player, Frustum frustum, CallbackInfoReturnable<BlockState> cir) {
        if (FreecamCollision.suffocating()) cir.setReturnValue(FreecamCollision.blockAtCamera());
    }
}
