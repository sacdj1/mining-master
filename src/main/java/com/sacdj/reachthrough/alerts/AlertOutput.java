package com.sacdj.reachthrough.alerts;

import com.mojang.blaze3d.audio.SoundBuffer;
import com.mojang.text2speech.Narrator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.JOrbisAudioStream;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.ConstantFloat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileInputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Where Alerts' notifications go: sounds (registered or any .ogg file on disk), desktop notifications,
 * text-to-speech and the Alerts HUD text queue.
 */
public final class AlertOutput {
    private AlertOutput() {}

    private static final Logger LOG = LoggerFactory.getLogger("Mining Master");
    private static final String NS = "reachthrough";
    private static final String FILE_PREFIX = "sounds/alerts/file_";

    // ---- sounds

    /** Plays a registered sound at volume/pitch. Works on the title screen too (not tied to the world). */
    public static void play(SoundEvent event, float volume, float pitch) {
        if (event == null) return;
        play(new FixedSound(event.location(), null, volume, pitch));
    }

    /** Plays an .ogg file from disk. False if there is no such file. */
    public static boolean playFile(String path, float volume, float pitch) {
        if (path == null || path.isBlank()) return false;
        File f = new File(path.strip());
        if (!f.isFile()) return false;
        String key = Integer.toHexString(f.getAbsolutePath().hashCode());
        FILES.put(key, f);
        play(new FixedSound(Identifier.fromNamespaceAndPath(NS, "alerts/file_" + key), Identifier.fromNamespaceAndPath(NS, "alerts/file_" + key), volume, pitch));
        return true;
    }

    public static SoundEvent registered(String id) {
        if (id == null || id.isBlank()) return null;
        Identifier i = Identifier.tryParse(id.strip());
        return i == null ? null : BuiltInRegistries.SOUND_EVENT.getValue(i);
    }

    public static <T> T pick(List<T> list) {
        if (list == null || list.isEmpty()) return null;
        return list.size() == 1 ? list.get(0) : list.get(ThreadLocalRandom.current().nextInt(list.size()));
    }

    /** Volume that comes out at {@code amount} of full loudness whatever the Master slider is (Master still caps it). */
    public static float overrideVolume(double amount) {
        float master = Minecraft.getInstance().options.getSoundSourceVolume(SoundSource.MASTER);
        return master > 0.001f ? (float) (amount / master) : 0f;
    }

    private static void play(SoundInstance s) {
        Minecraft.getInstance().getSoundManager().play(s);
    }

    /** Files behind our "reachthrough:sounds/alerts/file_<key>.ogg" paths, read by the SoundBufferLibrary mixin. */
    private static final Map<String, File> FILES = new ConcurrentHashMap<>();

    /** From SoundBufferLibraryMixin: the buffer for one of our file sounds, else null (load normally). */
    public static CompletableFuture<SoundBuffer> loadFile(Identifier location) {
        if (!NS.equals(location.getNamespace()) || !location.getPath().startsWith(FILE_PREFIX)) return null;
        String key = location.getPath().substring(FILE_PREFIX.length()).replace(".ogg", "");
        File f = FILES.get(key);
        if (f == null) return null;
        return CompletableFuture.supplyAsync(() -> {
            try (FileInputStream in = new FileInputStream(f); JOrbisAudioStream stream = new JOrbisAudioStream(in)) {
                ByteBuffer data = stream.readAll();
                return new SoundBuffer(data, stream.getFormat());
            } catch (Exception e) {
                LOG.warn("Alerts: couldn't play {}: {}", f, e.toString());
                throw new CompletionException(e);
            }
        });
    }

    /**
     * A non-positional sound on the Master channel. For a file sound, {@code file} is set and it resolves to a
     * Sound pointing at our fake path instead of looking anything up in sounds.json (no resource has to exist).
     * Never cached: the file can change between plays.
     */
    private static final class FixedSound extends AbstractSoundInstance {
        private final Identifier file;

        FixedSound(Identifier id, Identifier file, float volume, float pitch) {
            super(id, SoundSource.MASTER, RandomSource.create());
            this.file = file;
            this.volume = volume;
            this.pitch = pitch;
            this.relative = true;
            this.attenuation = SoundInstance.Attenuation.NONE;
        }

        @Override
        public WeighedSoundEvents getOrResolve(SoundManager manager) {
            if (file == null) return super.getOrResolve(manager);
            sound = new Sound(file, ConstantFloat.of(1f), ConstantFloat.of(1f), 1, Sound.Type.FILE, false, false, 16);
            WeighedSoundEvents events = new WeighedSoundEvents(identifier, null);
            events.addSound(sound);
            soundEvent = events;
            return events;
        }
    }

    // ---- desktop notifications

    public enum FocusMode { Always, OnlyUnfocused, OnlyFocused }

    public static void system(String title, String text, FocusMode mode) {
        boolean focused = Minecraft.getInstance().isWindowActive();
        boolean allowed = switch (mode) {
            case Always -> true;
            case OnlyUnfocused -> !focused;
            case OnlyFocused -> focused;
        };
        if (!allowed) return;
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        List<String> cmd = new ArrayList<>();
        if (os.contains("linux") || os.contains("bsd")) {
            cmd.addAll(List.of("notify-send", "-a", "Mining Master", title, text));
        } else if (os.contains("mac")) {
            cmd.addAll(List.of("osascript", "-e", "display notification " + quote(text) + " with title " + quote(title)));
        } else if (os.contains("win")) {
            String ps = "[Windows.UI.Notifications.ToastNotificationManager, Windows.UI.Notifications, ContentType = WindowsRuntime] > $null;"
                + "$t = [Windows.UI.Notifications.ToastNotificationManager]::GetTemplateContent([Windows.UI.Notifications.ToastTemplateType]::ToastText02);"
                + "$x = $t.GetElementsByTagName('text');"
                + "$x.Item(0).AppendChild($t.CreateTextNode(" + psQuote(title) + ")) > $null;"
                + "$x.Item(1).AppendChild($t.CreateTextNode(" + psQuote(text) + ")) > $null;"
                + "[Windows.UI.Notifications.ToastNotificationManager]::CreateToastNotifier('Mining Master').Show([Windows.UI.Notifications.ToastNotification]::new($t))";
            cmd.addAll(List.of("powershell", "-NoProfile", "-WindowStyle", "Hidden", "-Command", ps));
        } else return;
        try {
            new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        } catch (Exception e) {
            LOG.warn("Alerts: desktop notification failed: {}", e.toString());
        }
    }

    private static String quote(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static String psQuote(String s) {
        return "'" + s.replace("'", "''") + "'";
    }

    // ---- text to speech

    private static Narrator narrator;

    /** Reads text aloud through the OS speech engine (not the vanilla Narrator option, which may be off). */
    public static void speak(String text) {
        try {
            if (narrator == null) narrator = Narrator.getNarrator();
            narrator.say(text, false, 1f);
        } catch (Throwable t) {
            LOG.warn("Alerts: text to speech failed: {}", t.toString());
        }
    }

    // ---- HUD text

    public record HudEntry(Component text, long addedAt, long durationMs) {}

    private static final List<HudEntry> HUD = new ArrayList<>();

    public static void hud(Component text, double seconds) {
        HUD.add(new HudEntry(text, System.currentTimeMillis(), (long) (seconds * 1000)));
        if (HUD.size() > 50) HUD.remove(0);
    }

    public static List<HudEntry> hudEntries() {
        long now = System.currentTimeMillis();
        HUD.removeIf(e -> now - e.addedAt() > e.durationMs());
        return HUD;
    }
}
