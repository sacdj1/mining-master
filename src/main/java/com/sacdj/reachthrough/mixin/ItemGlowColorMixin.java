package com.sacdj.reachthrough.mixin;

import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Item Glow: the outline colour of a glowing floor item (the renderer reads it from getTeamColor). */
@Mixin(Entity.class)
public abstract class ItemGlowColorMixin {
    @Inject(method = "getTeamColor", at = @At("HEAD"), cancellable = true)
    private void reachthrough$itemGlowColor(CallbackInfoReturnable<Integer> cir) {
        Integer c = com.sacdj.reachthrough.modules.ItemGlow.outline((Entity) (Object) this);
        if (c != null) cir.setReturnValue(c);
    }
}
