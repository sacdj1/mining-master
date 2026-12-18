package com.sacdj.reachthrough.mixin;

import com.sacdj.reachthrough.ChatStackGuard;
import meteordevelopment.meteorclient.systems.modules.misc.BetterChat;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Anti-spam: equal text only stacks when the hover / click data match too (see ChatStackGuard). */
@Mixin(value = BetterChat.class, remap = false)
public abstract class AsteroidBetterChatMixin {
    @Unique private Component reachthrough$incoming;
    @Unique private Component reachthrough$old;

    @Inject(method = "appendAntiSpam", at = @At("HEAD"))
    private void reachthrough$start(Component text, CallbackInfoReturnable<?> cir) {
        reachthrough$incoming = text;
        reachthrough$old = null;
    }

    @Redirect(method = "appendAntiSpam", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/chat/GuiMessage;content()Lnet/minecraft/network/chat/Component;"))
    private Component reachthrough$old(GuiMessage msg) {
        Component c = msg.content();
        reachthrough$old = c;
        return c;
    }

    @Redirect(method = "appendAntiSpam", at = @At(value = "INVOKE", target = "Ljava/lang/String;equals(Ljava/lang/Object;)Z"))
    private boolean reachthrough$equals(String a, Object b) {
        return a.equals(b) && ChatStackGuard.sameData(reachthrough$incoming, reachthrough$old);
    }
}
