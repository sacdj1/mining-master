package com.sacdj.reachthrough.mixin;

import com.sacdj.reachthrough.modules.ItemInfo;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Item Info rarity tint behind hotbar items (badges already come from the itemDecorations hook). */
@Mixin(Hud.class)
public abstract class HudHotbarMixin {
    @Inject(method = "extractSlot", at = @At("HEAD"))
    private void reachthrough$hotbarTint(GuiGraphicsExtractor g, int x, int y, DeltaTracker delta, Player player, ItemStack stack, int seed, CallbackInfo ci) {
        if (ItemInfo.hotbarBackgrounds()) ItemInfo.drawBackground(g, stack, x, y);
        com.sacdj.reachthrough.ItemSearch.drawHighlight(g, stack, x, y);
    }

    /** Clear Slots: marks on hotbar slots (show-marks Always). */
    @Inject(method = "extractSlot", at = @At("RETURN"))
    private void reachthrough$hotbarMark(GuiGraphicsExtractor g, int x, int y, DeltaTracker delta, Player player, ItemStack stack, int seed, CallbackInfo ci) {
        com.sacdj.reachthrough.modules.ClearSlots.drawHotbarMark(g, stack, x, y);
    }
}
