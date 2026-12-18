package com.sacdj.reachthrough.mixin;

import com.mojang.blaze3d.audio.SoundBuffer;
import com.sacdj.reachthrough.alerts.AlertOutput;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.CompletableFuture;

/** Alerts: plays .ogg files picked from disk (reachthrough:sounds/alerts/file_*), skipping the resource lookup and the cache. */
@Mixin(SoundBufferLibrary.class)
public abstract class SoundBufferLibraryMixin {
    @Inject(method = "getCompleteBuffer", at = @At("HEAD"), cancellable = true)
    private void reachthrough$alertFile(Identifier location, CallbackInfoReturnable<CompletableFuture<SoundBuffer>> cir) {
        CompletableFuture<SoundBuffer> f = AlertOutput.loadFile(location);
        if (f != null) cir.setReturnValue(f);
    }
}
