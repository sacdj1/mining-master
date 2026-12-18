package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.ReachThroughAddon;
import meteordevelopment.meteorclient.events.game.ReceiveMessageEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.StringListSetting;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.ChatFormatting;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Plays a sound (and optionally marks the message / pops a desktop notification) when someone says your name in chat. */
@Works(Works.Where.Anywhere)
public class MentionPing extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgAlert = settings.createGroup("Alert");

    public enum Sound { Pling, Bell, Chime, Orb, LevelUp }

    private final Setting<Boolean> ownName = sgGeneral.add(new BoolSetting.Builder()
        .name("your-name")
        .description("Ping on your own username.")
        .defaultValue(true)
        .build()
    );

    private final Setting<List<String>> extraNames = sgGeneral.add(new StringListSetting.Builder()
        .name("other-names")
        .description("Nicknames or other words that should ping you too (whole words, any case).")
        .defaultValue(new ArrayList<>())
        .build()
    );

    private final Setting<Boolean> ignoreOwn = sgGeneral.add(new BoolSetting.Builder()
        .name("ignore-your-messages")
        .description("Don't ping on messages you sent yourself (your name before the first \":\").")
        .defaultValue(true)
        .build()
    );

    private final Setting<List<String>> ignorePhrases = sgGeneral.add(new StringListSetting.Builder()
        .name("ignore-if-contains")
        .description("Don't ping when the message contains any of these (e.g. \"joined\", \"left\").")
        .defaultValue(new ArrayList<>(List.of("joined", "left")))
        .build()
    );

    private final Setting<Double> cooldown = sgGeneral.add(new DoubleSetting.Builder()
        .name("cooldown")
        .description("Seconds between pings, so a spam of mentions is one ping.")
        .defaultValue(1)
        .range(0, 30)
        .sliderRange(0, 5)
        .build()
    );

    private final Setting<Sound> sound = sgAlert.add(new EnumSetting.Builder<Sound>()
        .name("sound")
        .description("Ping sound.")
        .defaultValue(Sound.Pling)
        .build()
    );

    private final Setting<Double> volume = sgAlert.add(new DoubleSetting.Builder()
        .name("volume")
        .defaultValue(1)
        .range(0, 2)
        .sliderRange(0, 2)
        .build()
    );

    private final Setting<Double> pitch = sgAlert.add(new DoubleSetting.Builder()
        .name("pitch")
        .defaultValue(1.4)
        .range(0.5, 2)
        .sliderRange(0.5, 2)
        .build()
    );

    private final Setting<Boolean> highlight = sgAlert.add(new BoolSetting.Builder()
        .name("mark-message")
        .description("Put a gold » in front of messages that mention you, so you can spot them in chat.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> desktop = sgAlert.add(new BoolSetting.Builder()
        .name("desktop-notification")
        .description("Also show a desktop notification with the message while the game window isn't focused.")
        .defaultValue(true)
        .build()
    );

    public MentionPing() {
        super(ReachThroughAddon.CATEGORY, "mention-ping", "Pings you (sound, mark, desktop notification) when your name is said in chat.");
    }

    private long lastPing;

    @EventHandler
    private void onMessage(ReceiveMessageEvent event) {
        if (mc.player == null) return;
        String text = event.getMessage().getString();
        String lower = text.toLowerCase(Locale.ROOT);

        List<String> names = new ArrayList<>();
        if (ownName.get()) names.add(mc.player.getGameProfile().name());
        for (String n : extraNames.get()) if (!n.isBlank()) names.add(n.trim());
        if (names.isEmpty()) return;

        if (ignoreOwn.get()) {
            int colon = text.indexOf(':');
            String me = mc.player.getGameProfile().name().toLowerCase(Locale.ROOT);
            if (colon > 0 && text.substring(0, colon).toLowerCase(Locale.ROOT).contains(me)) return;
        }
        for (String p : ignorePhrases.get()) if (!p.isBlank() && lower.contains(p.toLowerCase(Locale.ROOT))) return;

        boolean hit = false;
        for (String n : names) {
            if (Pattern.compile("(?<![A-Za-z0-9_])" + Pattern.quote(n) + "(?![A-Za-z0-9_])", Pattern.CASE_INSENSITIVE).matcher(text).find()) {
                hit = true;
                break;
            }
        }
        if (!hit) return;

        if (highlight.get()) {
            event.setMessage(Component.literal("» ").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD).append(event.getMessage()));
        }

        long now = System.currentTimeMillis();
        if (now - lastPing < cooldown.get() * 1000) return;
        lastPing = now;

        float v = volume.get().floatValue(), p = pitch.get().floatValue();
        SimpleSoundInstance s = switch (sound.get()) {
            case Pling -> SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING.value(), p, v);
            case Bell -> SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_BELL.value(), p, v);
            case Chime -> SimpleSoundInstance.forUI(SoundEvents.AMETHYST_BLOCK_CHIME, p, v);
            case Orb -> SimpleSoundInstance.forUI(SoundEvents.EXPERIENCE_ORB_PICKUP, p, v);
            case LevelUp -> SimpleSoundInstance.forUI(SoundEvents.PLAYER_LEVELUP, p, v);
        };
        mc.getSoundManager().play(s);

        if (desktop.get() && !mc.isWindowActive()) {
            try {
                // Straight to the desktop's notification service (notify-send isn't always installed).
                String body = text.length() > 200 ? text.substring(0, 200) + "..." : text;
                new ProcessBuilder("gdbus", "call", "--session", "--dest", "org.freedesktop.Notifications",
                    "--object-path", "/org/freedesktop/Notifications", "--method", "org.freedesktop.Notifications.Notify",
                    "Minecraft", "0", "", "Mentioned in chat", body, "[]", "{}", "6000")
                    .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            } catch (Exception ignored) {
                // no gdbus: the sound still played
            }
        }
    }
}
