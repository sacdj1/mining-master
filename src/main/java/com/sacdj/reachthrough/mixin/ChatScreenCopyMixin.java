package com.sacdj.reachthrough.mixin;

import com.sacdj.reachthrough.ChatCopy;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.input.MouseButtonEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Better Chat: middle-click a chat message to copy it. */
@Mixin(ChatScreen.class)
public abstract class ChatScreenCopyMixin {
    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void reachthrough$middleClickCopy(MouseButtonEvent event, boolean doubleClick, CallbackInfoReturnable<Boolean> cir) {
        if (event.button() == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_MIDDLE && ChatCopy.copyAt(event.x(), event.y())) cir.setReturnValue(true);
    }
}
