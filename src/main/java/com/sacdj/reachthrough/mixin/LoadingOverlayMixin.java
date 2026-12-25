package com.sacdj.reachthrough.mixin;

import com.sacdj.reachthrough.HideReloadScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.minecraft.util.Util;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Annoyances hide-reload-screen: the reload screen isn't drawn. Drawing is also what starts its fade-in timer and what
 * removes it at the end, so both are done here instead (tick() still finishes the reload itself).
 */
@Mixin(LoadingOverlay.class)
public abstract class LoadingOverlayMixin {
    @Shadow @Final private Minecraft minecraft;
    @Shadow @Final private boolean fadeIn;
    @Shadow private long fadeInStart;
    @Shadow private long fadeOutStart;

    @Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true)
    private void reachthrough$hide(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (!HideReloadScreen.active()) return;
        if (fadeIn && fadeInStart == -1L) fadeInStart = Util.getMillis() - 1000L; // ready to finish as soon as the reload is done
        if (fadeOutStart != -1L) minecraft.gui.setOverlay(null); // tick() finished it: take it away now
        ci.cancel();
    }
}
