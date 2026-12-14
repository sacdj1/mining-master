package com.sacdj.reachthrough.mixin;

import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.List;

/** What Better Chat's middle-click copy needs to find the chat line under the mouse. */
@Mixin(ChatComponent.class)
public interface ChatComponentAccessor {
    @Accessor("trimmedMessages")
    List<GuiMessage.Line> reachthrough$trimmedMessages();

    @Accessor("chatScrollbarPos")
    int reachthrough$scrollPos();

    @Invoker("getScale")
    double reachthrough$getScale();

    @Invoker("getWidth")
    int reachthrough$getWidth();

    @Invoker("getLineHeight")
    int reachthrough$getLineHeight();
}
