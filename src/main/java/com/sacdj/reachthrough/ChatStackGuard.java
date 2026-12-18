package com.sacdj.reachthrough;

import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.misc.BetterChat;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Better Chat anti-spam stacks messages whose text is the same. With exact-stacking on, they must also carry the
 * same hover and click data: an item shown in chat with a changed enchant (same name, different lore) stays its own line.
 */
public final class ChatStackGuard {
    private ChatStackGuard() {}

    private static Setting<Boolean> exact;

    public static void install() {
        BetterChat bc = Modules.get().get(BetterChat.class);
        if (bc == null) return;
        SettingGroup g = bc.settings.createGroup("Anti Spam Stacking");
        exact = g.add(new BoolSetting.Builder()
            .name("only-stack-exact-matches")
            .description("Anti-spam only stacks messages (2), (3)... when their hover and click data match too, not just the text. "
                + "So an item in chat whose lore changed (another enchant, an upgrade) isn't merged into the old line.")
            .defaultValue(true)
            .build());
    }

    public static boolean on() { return exact != null && exact.get(); }

    /** Hover / click data in order, one entry per change. */
    private static List<Object> data(Component c) {
        List<Object> out = new ArrayList<>();
        if (c == null) return out;
        c.visit((Style style, String s) -> {
            HoverEvent h = style.getHoverEvent();
            ClickEvent k = style.getClickEvent();
            if (h != null || k != null) {
                List<Object> pair = java.util.Arrays.asList(h, k);
                if (out.isEmpty() || !out.get(out.size() - 1).equals(pair)) out.add(pair);
            }
            return Optional.empty();
        }, Style.EMPTY);
        return out;
    }

    /** Whether two messages with equal text may stack. */
    public static boolean sameData(Component incoming, Component old) {
        if (!on() || incoming == null || old == null) return true;
        try {
            return data(incoming).equals(data(old));
        } catch (RuntimeException e) {
            return false; // can't tell: keep them apart
        }
    }
}
