package com.sacdj.reachthrough.mixin;

import com.sacdj.reachthrough.modules.HoverShot;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Hover Shot: the screen draws (hover, tooltip) with a pinned mouse position. */
@Mixin(Screen.class)
public abstract class ScreenMouseMixin {
    @ModifyVariable(method = "extractRenderStateWithTooltipAndSubtitles", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private int reachthrough$pinX(int x) {
        return HoverShot.mouse((Screen) (Object) this, x, false);
    }

    @ModifyVariable(method = "extractRenderStateWithTooltipAndSubtitles", at = @At("HEAD"), argsOnly = true, ordinal = 1)
    private int reachthrough$pinY(int y) {
        return HoverShot.mouse((Screen) (Object) this, y, true);
    }
}
