package com.sacdj.reachthrough.mixin;

import com.sacdj.reachthrough.modules.FreeMouse;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Free Mouse (dev): no re-grabbing the cursor and no camera turning while it's on. */
@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {
    @Inject(method = "grabMouse", at = @At("HEAD"), cancellable = true)
    private void reachthrough$noGrab(CallbackInfo ci) {
        if (FreeMouse.on()) ci.cancel();
    }

    @Inject(method = "turnPlayer", at = @At("HEAD"), cancellable = true)
    private void reachthrough$noTurn(double movementTime, CallbackInfo ci) {
        if (FreeMouse.on()) ci.cancel();
    }
}
