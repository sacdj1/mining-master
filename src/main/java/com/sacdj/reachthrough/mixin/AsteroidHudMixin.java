package com.sacdj.reachthrough.mixin;

import com.sacdj.reachthrough.hud.HudHideKeys;
import meteordevelopment.meteorclient.systems.hud.Hud;
import meteordevelopment.meteorclient.systems.hud.HudElement;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** HUD drawing: an element held hidden by its Hide Key isn't drawn (the editor still draws it). */
@Mixin(value = Hud.class, remap = false)
public abstract class AsteroidHudMixin {
    @Redirect(method = "onRender", at = @At(value = "INVOKE", target = "Lmeteordevelopment/meteorclient/systems/hud/HudElement;isActive()Z"))
    private boolean reachthrough$hideKey(HudElement e) {
        return HudHideKeys.shown(e);
    }
}
