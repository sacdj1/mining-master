package com.sacdj.reachthrough;

import com.sacdj.reachthrough.mixin.ChatComponentAccessor;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.misc.BetterChat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * Adds "middle-click-copy" to Asteroid's Better Chat: middle-click a message in the open chat to copy it.
 * The whole message is copied, even when it's wrapped over several lines.
 */
public final class ChatCopy {
    public enum What { WholeMessage, ClickedLine }

    private static BetterChat betterChat;
    private static Setting<Boolean> enabled;
    private static Setting<What> what;
    private static Setting<Boolean> keepColors;
    private static Setting<Boolean> notify;

    private ChatCopy() {}

    public static void install() {
        betterChat = Modules.get().get(BetterChat.class);
        if (betterChat == null) return;
        SettingGroup g = betterChat.settings.createGroup("Copy");
        enabled = g.add(new BoolSetting.Builder()
            .name("middle-click-copy")
            .description("Middle-click a chat message (with chat open) to copy it to the clipboard.")
            .defaultValue(true)
            .build());
        what = g.add(new EnumSetting.Builder<What>()
            .name("copy")
            .description("WholeMessage = the full message even if it wraps over several lines. ClickedLine = only the line you clicked.")
            .defaultValue(What.WholeMessage)
            .visible(enabled::get)
            .build());
        keepColors = g.add(new BoolSetting.Builder()
            .name("keep-color-codes")
            .description("Copy with § colour codes (paste-able into signs, books, plugins...). Off = plain text.")
            .defaultValue(false)
            .visible(enabled::get)
            .build());
        notify = g.add(new BoolSetting.Builder()
            .name("copied-notice")
            .description("Show \"Copied\" above the hotbar.")
            .defaultValue(true)
            .visible(enabled::get)
            .build());
    }

    /** Copies the chat message at this screen position. True if something was copied. */
    public static boolean copyAt(double mouseX, double mouseY) {
        if (betterChat == null || enabled == null || !betterChat.isActive() || !enabled.get()) return false;
        Minecraft mc = Minecraft.getInstance();
        ChatComponent chat = mc.gui.hud.getChat();
        if (chat == null) return false;
        ChatComponentAccessor acc = (ChatComponentAccessor) chat;
        List<GuiMessage.Line> lines = acc.reachthrough$trimmedMessages();
        double scale = acc.reachthrough$getScale();
        int lineH = acc.reachthrough$getLineHeight();
        if (lines.isEmpty() || scale <= 0 || lineH <= 0) return false;

        // Same layout as ChatComponent: 40 px above the bottom, lines stacked upward, everything scaled.
        double chatX = mouseX / scale - 4;
        double chatY = (mc.getWindow().getGuiScaledHeight() - mouseY - 40) / (scale * lineH);
        if (chatX < -4 || chatX > Math.floor(acc.reachthrough$getWidth() / scale) + 8) return false;
        int visible = Math.min(chat.getLinesPerPage(), lines.size() - acc.reachthrough$scrollPos());
        if (chatY < 0 || chatY >= visible) return false;
        int index = (int) Math.floor(chatY) + acc.reachthrough$scrollPos();
        if (index < 0 || index >= lines.size()) return false;

        GuiMessage.Line line = lines.get(index);
        String text;
        if (what.get() == What.ClickedLine) {
            StringBuilder sb = new StringBuilder();
            line.content().accept((i, style, cp) -> {
                if (keepColors.get() && style.getColor() != null) {
                    Character code = legacy(style.getColor().getValue());
                    if (code != null) sb.append('§').append(code);
                }
                sb.appendCodePoint(cp);
                return true;
            });
            text = sb.toString();
        } else {
            Component msg = line.parent().content();
            text = keepColors.get() ? withCodes(msg) : msg.getString();
        }
        if (text.isBlank()) return false;
        mc.keyboardHandler.setClipboard(text);
        if (notify.get() && mc.player != null) mc.player.sendOverlayMessage(Component.literal("Copied: " + (text.length() > 60 ? text.substring(0, 60) + "..." : text)));
        return true;
    }

    /** Component as text with § colour codes for the legacy colours it uses. */
    private static String withCodes(Component c) {
        StringBuilder sb = new StringBuilder();
        c.visit((style, s) -> {
            if (style.getColor() != null) {
                Character code = legacy(style.getColor().getValue());
                if (code != null) sb.append('§').append(code);
            }
            sb.append(s);
            return java.util.Optional.empty();
        }, net.minecraft.network.chat.Style.EMPTY);
        return sb.toString();
    }

    /** Legacy colour code (0-9, a-f) for one of the 16 chat colours, or null for any other colour. */
    private static Character legacy(int rgb) {
        net.minecraft.ChatFormatting[] all = net.minecraft.ChatFormatting.values();
        for (int i = 0; i < 16 && i < all.length; i++) {
            net.minecraft.network.chat.TextColor tc = net.minecraft.network.chat.TextColor.fromLegacyFormat(all[i]);
            if (tc != null && (tc.getValue() & 0xFFFFFF) == (rgb & 0xFFFFFF)) return "0123456789abcdef".charAt(i);
        }
        return null;
    }
}
