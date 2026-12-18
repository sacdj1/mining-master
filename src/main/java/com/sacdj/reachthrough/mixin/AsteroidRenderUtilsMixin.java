package com.sacdj.reachthrough.mixin;

import com.sacdj.reachthrough.modules.ItemInfo;
import meteordevelopment.meteorclient.utils.render.RenderUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Asteroid's HUD items (armor HUD etc.) go through RenderUtils.drawItem, which skips itemDecorations when the
 * element hides counts/durability - so Item Info's badges never ran there. Tint before the item, badges after
 * (only when decorations are off; otherwise the itemDecorations hook already draws them).
 */
@Mixin(value = RenderUtils.class, remap = false)
public abstract class AsteroidRenderUtilsMixin {
    @Inject(method = "drawItem(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/world/item/ItemStack;IIFZLjava/lang/String;Z)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;item(Lnet/minecraft/world/item/ItemStack;II)V"))
    private static void reachthrough$hudTint(GuiGraphicsExtractor g, ItemStack stack, int x, int y, float scale, boolean overlay, String count, boolean unscaled, CallbackInfo ci) {
        if (ItemInfo.hudBackgrounds()) ItemInfo.drawBackground(g, stack, (int) (x / scale), (int) (y / scale));
        com.sacdj.reachthrough.ItemSearch.drawHighlight(g, stack, (int) (x / scale), (int) (y / scale));
    }

    @Inject(method = "drawItem(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/world/item/ItemStack;IIFZLjava/lang/String;Z)V",
        at = @At(value = "INVOKE", target = "Lorg/joml/Matrix3x2fStack;popMatrix()Lorg/joml/Matrix3x2fStack;"))
    private static void reachthrough$hudBadges(GuiGraphicsExtractor g, ItemStack stack, int x, int y, float scale, boolean overlay, String count, boolean unscaled, CallbackInfo ci) {
        if (!overlay && ItemInfo.hudBackgrounds()) ItemInfo.drawBadges(g, Minecraft.getInstance().font, stack, (int) (x / scale), (int) (y / scale));
    }
}
