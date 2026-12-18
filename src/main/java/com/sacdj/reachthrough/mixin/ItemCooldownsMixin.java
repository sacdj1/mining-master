package com.sacdj.reachthrough.mixin;

import com.sacdj.reachthrough.hud.CooldownHud;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemCooldowns;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Remembers how long each cooldown is, so the cooldown HUD can show the time left. */
@Mixin(ItemCooldowns.class)
public abstract class ItemCooldownsMixin {
    @Inject(method = "onCooldownStarted", at = @At("HEAD"))
    private void reachthrough$started(Identifier group, int ticks, CallbackInfo ci) {
        CooldownHud.DURATIONS.put(group, ticks);
    }
}
