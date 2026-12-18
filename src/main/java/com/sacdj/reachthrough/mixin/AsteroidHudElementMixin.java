package com.sacdj.reachthrough.mixin;

import com.sacdj.reachthrough.hud.HudHideKeys;
import meteordevelopment.meteorclient.systems.hud.HudElement;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every HUD element gets the Hide Key settings. */
@Mixin(value = HudElement.class, remap = false)
public abstract class AsteroidHudElementMixin {
    @Inject(method = "<init>", at = @At("TAIL"))
    private void reachthrough$hideKey(CallbackInfo ci) {
        HudHideKeys.add((HudElement) (Object) this);
    }
}
