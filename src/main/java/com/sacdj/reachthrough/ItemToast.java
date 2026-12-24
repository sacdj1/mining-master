package com.sacdj.reachthrough;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;

/**
 * A toast like Meteor's, but its icon is a whole item stack: DF items are re-skinned sticks, scutes, heads... and
 * only the full stack (its item_model, custom model data, profile) shows the resource pack's texture and model.
 * Meteor's toast only takes a plain item.
 */
public class ItemToast implements Toast {
    private static final Identifier TEXTURE = Identifier.parse("toast/advancement");
    private static final int TITLE_COLOR = 0xFF913DE2, TEXT_COLOR = 0xFFDCDCDC;

    private final Component title, text;
    private final ItemStack icon;
    private final long duration;
    private final boolean sound;
    private long start = -1;
    private boolean played;
    private Visibility visibility = Visibility.SHOW;

    public ItemToast(String title, String text, ItemStack icon, long durationMs, boolean sound) {
        this.title = Component.literal(title);
        this.text = text == null ? null : Component.literal(text);
        this.icon = icon == null || icon.isEmpty() ? null : icon.copyWithCount(1);
        this.duration = durationMs;
        this.sound = sound;
    }

    public static void show(String title, String text, ItemStack icon) { show(title, text, icon, 6000); }

    public static void show(String title, String text, ItemStack icon, long durationMs) {
        Minecraft.getInstance().gui.toastManager().addToast(new ItemToast(title, text, icon, durationMs, true));
    }

    @Override
    public Visibility getWantedVisibility() { return visibility; }

    @Override
    public void update(ToastManager manager, long time) {
        if (start < 0) start = time;
        visibility = time - start >= duration ? Visibility.HIDE : Visibility.SHOW;
        if (sound && !played) {
            played = true;
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_CHIME.value(), 1.2f, 1f));
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, Font font, long time) {
        g.blitSprite(RenderPipelines.GUI_TEXTURED, TEXTURE, 0, 0, width(), height());
        int x = icon != null ? 28 : 12, y = 12;
        if (text != null) {
            g.text(font, text, x, 18, TEXT_COLOR, false);
            y = 7;
        }
        g.text(font, title, x, y, TITLE_COLOR, false);
        if (icon != null) g.item(icon, 8, 8);
    }
}
