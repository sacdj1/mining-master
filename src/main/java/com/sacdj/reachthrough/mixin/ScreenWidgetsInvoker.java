package com.sacdj.reachthrough.mixin;

import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Lets Saved Recipes add real buttons to a menu screen (and take them away again). */
@Mixin(Screen.class)
public interface ScreenWidgetsInvoker {
    @Invoker("addRenderableWidget")
    <T extends GuiEventListener & net.minecraft.client.gui.components.Renderable & net.minecraft.client.gui.narration.NarratableEntry> T reachthrough$addRenderableWidget(T widget);

    @Invoker("removeWidget")
    void reachthrough$removeWidget(GuiEventListener widget);
}
