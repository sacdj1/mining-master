package com.sacdj.reachthrough.mixin;

import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.systems.hud.HudElement;
import meteordevelopment.meteorclient.systems.hud.HudRenderer;
import meteordevelopment.meteorclient.systems.hud.elements.InventoryHud;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Clear Slots: the marked-slot brackets on Meteor's Inventory HUD element too (same slot maths as its own item drawing). */
@Mixin(value = InventoryHud.class, remap = false)
public abstract class InventoryHudMixin extends HudElement {
    @Shadow @Final private Setting<Boolean> containers;
    @Shadow @Final private Setting<InventoryHud.Background> background;
    @Shadow private ItemStack getContainer() { return null; }
    @Shadow private double getScale() { return 1; }

    private InventoryHudMixin() { super(null); }

    @Inject(method = "render", at = @At("RETURN"))
    private void reachthrough$clearSlotMarks(HudRenderer renderer, CallbackInfo ci) {
        if (containers.get() && getContainer() != null) return; // showing a held shulker's contents, not your inventory
        boolean texture = background.get() == InventoryHud.Background.Texture;
        double scale = getScale();
        int bx = x, by = y;
        renderer.post(() -> {
            for (int row = 0; row < 3; row++)
                for (int col = 0; col < 9; col++) {
                    int ix = (int) (bx + ((texture ? 8 : 1) + col * 18) * scale);
                    int iy = (int) (by + ((texture ? 7 : 1) + row * 18) * scale);
                    com.sacdj.reachthrough.modules.ClearSlots.drawHudMark(renderer.graphics, 9 + row * 9 + col, ix, iy, (float) scale);
                }
        });
    }
}
