package com.sacdj.reachthrough.mixin;

import com.sacdj.reachthrough.modules.ItemInfo;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Item Info: rarity tint behind the item, drawn before the slot's item. */
@Mixin(AbstractContainerScreen.class)
public abstract class AbstractContainerScreenMixin {
    @org.spongepowered.asm.mixin.Shadow @org.spongepowered.asm.mixin.Final protected int imageWidth;
    @org.spongepowered.asm.mixin.Shadow @org.spongepowered.asm.mixin.Final protected int imageHeight;
    @org.spongepowered.asm.mixin.Shadow protected int titleLabelY;

    @Inject(method = "extractLabels", at = @At("RETURN"))
    private void reachthrough$menuTotal(GuiGraphicsExtractor g, int mouseX, int mouseY, CallbackInfo ci) {
        ItemInfo.drawMenuTotal(g, net.minecraft.client.Minecraft.getInstance().font, (AbstractContainerScreen<?>) (Object) this, imageWidth, imageHeight, titleLabelY);
        com.sacdj.reachthrough.modules.ProcessorBars.drawSummary(g, net.minecraft.client.Minecraft.getInstance().font, imageWidth);
    }

    @Inject(method = "extractSlot", at = @At("HEAD"))
    private void reachthrough$slotBackground(GuiGraphicsExtractor g, Slot slot, int mouseX, int mouseY, CallbackInfo ci) {
        ItemInfo.drawSlotBackground(g, slot);
        com.sacdj.reachthrough.modules.ProcessorBars.drawingSlot = slot;
    }

    @Inject(method = "extractSlot", at = @At("RETURN"))
    private void reachthrough$slotDone(GuiGraphicsExtractor g, Slot slot, int mouseX, int mouseY, CallbackInfo ci) {
        com.sacdj.reachthrough.modules.ClearSlots.drawMark(g, slot);
        com.sacdj.reachthrough.modules.ProcessorBars.drawingSlot = null;
    }

    /** Clear Slots: mark-key (a mouse button) over one of your slots marks / unmarks it, empty slots included. */
    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void reachthrough$markClick(net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
        Slot hovered = ((AbstractContainerScreenAccessor) this).reachthrough$hoveredSlot();
        if (hovered != null && com.sacdj.reachthrough.modules.ClearSlots.onMouseClicked(hovered, event.button())) cir.setReturnValue(true);
    }

    /** Clear Slots: mark-key (a keyboard key) over one of your slots marks / unmarks it. */
    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
    private void reachthrough$markKey(net.minecraft.client.input.KeyEvent event, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
        Slot hovered = ((AbstractContainerScreenAccessor) this).reachthrough$hoveredSlot();
        if (hovered != null && com.sacdj.reachthrough.modules.ClearSlots.onKeyPressed(hovered, event)) cir.setReturnValue(true);
    }

    /** Processor Bars: a Confirm Process click starts a job timer. */
    @Inject(method = "slotClicked(Lnet/minecraft/world/inventory/Slot;IILnet/minecraft/world/inventory/ContainerInput;)V", at = @At("HEAD"))
    private void reachthrough$slotClicked(Slot slot, int slotId, int button, net.minecraft.world.inventory.ContainerInput input, CallbackInfo ci) {
        com.sacdj.reachthrough.modules.ProcessorBars.onSlotClicked((AbstractContainerScreen<?>) (Object) this, slot);
    }

    /** Marks the item on your cursor, so Item Info can leave it plain (dont-show-while-held). */
    @Inject(method = "extractFloatingItem", at = @At("HEAD"))
    private void reachthrough$carriedStart(GuiGraphicsExtractor g, net.minecraft.world.item.ItemStack stack, int x, int y, String text, CallbackInfo ci) {
        ItemInfo.drawingCarried = true;
    }

    @Inject(method = "extractFloatingItem", at = @At("RETURN"))
    private void reachthrough$carriedEnd(GuiGraphicsExtractor g, net.minecraft.world.item.ItemStack stack, int x, int y, String text, CallbackInfo ci) {
        ItemInfo.drawingCarried = false;
    }
}
