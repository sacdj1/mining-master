package com.sacdj.reachthrough.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.sacdj.reachthrough.modules.FancySelect;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hides the vanilla block outline while Fancy Select draws its own (same hook Asteroid's block-selection uses). */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin {
    @Inject(method = "submitBlockOutline", at = @At("HEAD"), cancellable = true)
    private void reachthrough$hideOutline(PoseStack poseStack, SubmitNodeCollector collector, LevelRenderState state, CallbackInfo ci) {
        if (FancySelect.hidesVanilla()) ci.cancel();
    }
}
