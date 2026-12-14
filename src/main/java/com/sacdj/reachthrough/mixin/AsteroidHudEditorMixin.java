package com.sacdj.reachthrough.mixin;

import com.sacdj.reachthrough.hud.HudFreeMove;
import meteordevelopment.meteorclient.systems.hud.screens.HudEditorScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** HUD editor: snapping range 0 while the free-move key is held. */
@Mixin(value = HudEditorScreen.class, remap = false)
public abstract class AsteroidHudEditorMixin {
    @Inject(method = "getSnappingRange", at = @At("HEAD"), cancellable = true)
    private void reachthrough$freeMove(CallbackInfoReturnable<Integer> cir) {
        if (HudFreeMove.held()) cir.setReturnValue(0);
    }
}
