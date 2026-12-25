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
    @org.spongepowered.asm.mixin.Shadow protected int leftPos;
    @org.spongepowered.asm.mixin.Shadow protected int topPos;

    /** Saved Recipes: its buttons, added once the menu has its size and position. */
    @Inject(method = "init", at = @At("RETURN"))
    private void reachthrough$init(CallbackInfo ci) {
        com.sacdj.reachthrough.modules.SavedRecipes.onInit((AbstractContainerScreen<?>) (Object) this);
        com.sacdj.reachthrough.modules.MenuSearch.onInit((AbstractContainerScreen<?>) (Object) this);
    }

    @Inject(method = "extractLabels", at = @At("RETURN"))
    private void reachthrough$menuTotal(GuiGraphicsExtractor g, int mouseX, int mouseY, CallbackInfo ci) {
        com.sacdj.reachthrough.MenuStack.begin((AbstractContainerScreen<?>) (Object) this);
        ItemInfo.drawMenuTotal(g, net.minecraft.client.Minecraft.getInstance().font, (AbstractContainerScreen<?>) (Object) this, imageWidth, imageHeight, titleLabelY);
        com.sacdj.reachthrough.modules.ProcessorBars.drawSummary(g, net.minecraft.client.Minecraft.getInstance().font, imageWidth);
        com.sacdj.reachthrough.modules.ProcessorOutputs.draw(g, net.minecraft.client.Minecraft.getInstance().font, (AbstractContainerScreen<?>) (Object) this, leftPos, topPos, imageWidth, mouseX, mouseY);
        com.sacdj.reachthrough.modules.SavedRecipes.draw(g, net.minecraft.client.Minecraft.getInstance().font, (AbstractContainerScreen<?>) (Object) this, leftPos, topPos, imageWidth, mouseX, mouseY);
        g.pose().pushMatrix();
        g.pose().translate(-leftPos, -topPos);
        com.sacdj.reachthrough.modules.GuiHelpers.drawFlash(g, net.minecraft.client.Minecraft.getInstance().font, ((AbstractContainerScreen<?>) (Object) this).width);
        g.pose().popMatrix();
    }

    @Inject(method = "extractSlot", at = @At("HEAD"))
    private void reachthrough$slotBackground(GuiGraphicsExtractor g, Slot slot, int mouseX, int mouseY, CallbackInfo ci) {
        ItemInfo.drawingMenuSlot = true;
        ItemInfo.drawSlotBackground(g, slot);
        if (slot.hasItem()) com.sacdj.reachthrough.ItemSearch.drawHighlight(g, slot.getItem(), slot.x, slot.y);
        com.sacdj.reachthrough.modules.ProcessorBars.drawingSlot = slot;
    }

    @Inject(method = "extractSlot", at = @At("RETURN"))
    private void reachthrough$slotDone(GuiGraphicsExtractor g, Slot slot, int mouseX, int mouseY, CallbackInfo ci) {
        com.sacdj.reachthrough.modules.ClearSlots.drawMark(g, slot);
        com.sacdj.reachthrough.modules.MenuSearch.drawSlot(g, slot);
        com.sacdj.reachthrough.modules.ProcessorBars.drawingSlot = null;
        ItemInfo.drawingMenuSlot = false;
    }

    /** Clear Slots: mark-key (a mouse button) over one of your slots marks / unmarks it, empty slots included. */
    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void reachthrough$markClick(net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
        com.sacdj.reachthrough.modules.MenuSearch.onMouseClicked(event.x(), event.y());
        if (com.sacdj.reachthrough.modules.GuiHelpers.onMouseClicked(event.buttonInfo())) { cir.setReturnValue(true); return; }
        Slot hovered = ((AbstractContainerScreenAccessor) this).reachthrough$hoveredSlot();
        if (hovered != null && com.sacdj.reachthrough.modules.SavedRecipes.onGhostClick((AbstractContainerScreen<?>) (Object) this, hovered, event)) { cir.setReturnValue(true); return; }
        if (hovered != null && com.sacdj.reachthrough.modules.ClearSlots.onMouseClicked(hovered, event.button())) cir.setReturnValue(true);
    }

    /** Crafting Helper: a right-button drag of the panel / Save card (handled before the slot code can swallow it). */
    @Inject(method = "mouseDragged", at = @At("HEAD"), cancellable = true)
    private void reachthrough$dragPanel(net.minecraft.client.input.MouseButtonEvent event, double dx, double dy, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
        if (com.sacdj.reachthrough.modules.SavedRecipes.onMouseDragged((AbstractContainerScreen<?>) (Object) this, event)) cir.setReturnValue(true);
    }

    /** Crafting Helper: the wheel over the panel scrolls it / changes the xN fill amount (vanilla only gives it to slots). */
    @Inject(method = "mouseScrolled", at = @At("HEAD"), cancellable = true)
    private void reachthrough$scrollPanel(double mx, double my, double h, double v, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
        if (com.sacdj.reachthrough.modules.SavedRecipes.onMouseScrolled((AbstractContainerScreen<?>) (Object) this, mx, my, h, v)) cir.setReturnValue(true);
    }

    @Inject(method = "mouseReleased", at = @At("HEAD"), cancellable = true)
    private void reachthrough$dropPanel(net.minecraft.client.input.MouseButtonEvent event, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
        if (com.sacdj.reachthrough.modules.SavedRecipes.onMouseReleased((AbstractContainerScreen<?>) (Object) this, event)) cir.setReturnValue(true);
    }

    /** Clear Slots: mark-key (a keyboard key) over one of your slots marks / unmarks it. */
    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
    private void reachthrough$markKey(net.minecraft.client.input.KeyEvent event, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
        if (com.sacdj.reachthrough.modules.MenuSearch.onKeyPressed((AbstractContainerScreen<?>) (Object) this, event)) { cir.setReturnValue(true); return; }
        if (com.sacdj.reachthrough.modules.GuiHelpers.onKeyPressed(event)) { cir.setReturnValue(true); return; }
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
        ItemInfo.drawingMenuSlot = true;
    }

    @Inject(method = "extractFloatingItem", at = @At("RETURN"))
    private void reachthrough$carriedEnd(GuiGraphicsExtractor g, net.minecraft.world.item.ItemStack stack, int x, int y, String text, CallbackInfo ci) {
        ItemInfo.drawingCarried = false;
        ItemInfo.drawingMenuSlot = false;
    }
}
