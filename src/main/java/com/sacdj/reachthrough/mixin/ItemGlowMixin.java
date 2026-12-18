package com.sacdj.reachthrough.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Item Glow: floor items get the glowing outline. */
@Mixin(Minecraft.class)
public abstract class ItemGlowMixin {
    @Inject(method = "shouldEntityAppearGlowing", at = @At("HEAD"), cancellable = true)
    private void reachthrough$itemGlow(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (com.sacdj.reachthrough.modules.ItemGlow.glows(entity)) cir.setReturnValue(true);
    }
}
