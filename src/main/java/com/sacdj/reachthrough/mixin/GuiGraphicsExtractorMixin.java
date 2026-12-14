package com.sacdj.reachthrough.mixin;

import com.sacdj.reachthrough.modules.ItemInfo;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Item Info: lore badges on top of every slot-drawn item (hotbar and inventories). */
@Mixin(GuiGraphicsExtractor.class)
public abstract class GuiGraphicsExtractorMixin {
    @Inject(method = "itemDecorations(Lnet/minecraft/client/gui/Font;Lnet/minecraft/world/item/ItemStack;IILjava/lang/String;)V", at = @At("TAIL"))
    private void reachthrough$badges(Font font, ItemStack stack, int x, int y, String countText, CallbackInfo ci) {
        ItemInfo.drawBadges((GuiGraphicsExtractor) (Object) this, font, stack, x, y);
        com.sacdj.reachthrough.modules.ProcessorBars.drawOnItem((GuiGraphicsExtractor) (Object) this, font, stack, x, y);
    }
}
