package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.ReachThroughAddon;
import com.sacdj.reachthrough.hud.StatusHud;
import com.sacdj.reachthrough.mixin.AbstractSoundInstanceAccessor;
import meteordevelopment.meteorclient.events.world.PlaySoundEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.StringListSetting;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Shows every sound the game plays: its id, category, volume, pitch, how far away and how often it repeated.
 * In the Sound Listener HUD element, and optionally in chat and mining-master/sound-log.txt. Handy for finding
 * the id of a sound to use in Sound Reducer or Alerts.
 */
@Works(Works.Where.Anywhere)
public class SoundListener extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgFilter = settings.createGroup("Filter");
    private final SettingGroup sgShow = settings.createGroup("Show");

    private final Setting<Integer> keepSeconds = sgGeneral.add(new IntSetting.Builder()
        .name("keep-seconds")
        .description("How long a sound stays in the list after it was last heard.")
        .defaultValue(8)
        .range(1, 300)
        .sliderRange(1, 60)
        .build());

    private final Setting<Integer> maxLines = sgGeneral.add(new IntSetting.Builder()
        .name("max-lines")
        .description("Most sounds listed at once (newest first).")
        .defaultValue(12)
        .range(1, 60)
        .sliderRange(1, 30)
        .build());

    private final Setting<Boolean> groupRepeats = sgGeneral.add(new BoolSetting.Builder()
        .name("group-repeats")
        .description("One line per sound with a count (x5), instead of a line every time it plays.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> chat = sgGeneral.add(new BoolSetting.Builder()
        .name("chat")
        .description("Also print each sound in chat (only you see it). Repeats of the same sound within a second are skipped.")
        .defaultValue(false)
        .build());

    private final Setting<Boolean> logFile = sgGeneral.add(new BoolSetting.Builder()
        .name("log-file")
        .description("Also write every sound to mining-master/sound-log.txt.")
        .defaultValue(false)
        .build());

    private final Setting<List<String>> ignore = sgFilter.add(new StringListSetting.Builder()
        .name("ignore")
        .description("Sounds to leave out: any part of the id, or a regex. E.g. step, ambient, music.")
        .defaultValue(new ArrayList<>(List.of("music.", "ambient.")))
        .build());

    private final Setting<List<String>> only = sgFilter.add(new StringListSetting.Builder()
        .name("only")
        .description("If not empty, list only sounds matching one of these (any part of the id, or a regex).")
        .defaultValue(new ArrayList<>())
        .build());

    private final Setting<Boolean> ignoreUi = sgFilter.add(new BoolSetting.Builder()
        .name("ignore-ui-sounds")
        .description("Leave out menu clicks and other sounds that play on the UI channel.")
        .defaultValue(false)
        .build());

    private final Setting<Double> maxDistance = sgFilter.add(new DoubleSetting.Builder()
        .name("max-distance")
        .description("Leave out sounds farther than this many blocks (0 = any distance).")
        .defaultValue(0)
        .range(0, 512)
        .sliderRange(0, 64)
        .build());

    private final Setting<Boolean> showCategory = sgShow.add(new BoolSetting.Builder()
        .name("category").description("Show the sound's channel (blocks, players, ambient...).").defaultValue(true).build());
    private final Setting<Boolean> showVolume = sgShow.add(new BoolSetting.Builder()
        .name("volume").defaultValue(false).build());
    private final Setting<Boolean> showPitch = sgShow.add(new BoolSetting.Builder()
        .name("pitch").defaultValue(true).build());
    private final Setting<Boolean> showDistance = sgShow.add(new BoolSetting.Builder()
        .name("distance").description("Blocks away (\"here\" for sounds not placed in the world).").defaultValue(true).build());
    private final Setting<Boolean> showAge = sgShow.add(new BoolSetting.Builder()
        .name("age").description("Seconds since it was last heard.").defaultValue(false).build());
    private final Setting<Boolean> showNamespace = sgShow.add(new BoolSetting.Builder()
        .name("namespace").description("Keep the \"minecraft:\" in front of ids.").defaultValue(false).build());

    /** x / y / z: where it played (NaN for sounds not placed in the world). */
    private record Heard(String id, String source, float volume, float pitch, double distance, long at, int count, boolean cancelled,
                         double x, double y, double z) {
        boolean placed() { return !Double.isNaN(x); }
    }

    public enum SortBy { Recent, Closest, Both }

    private final Setting<SortBy> sortBy = sgGeneral.add(new meteordevelopment.meteorclient.settings.EnumSetting.Builder<SortBy>()
        .name("sort-by")
        .description("What the list cares about: Recent = newest first, Closest = nearest to where you are now first, Both = newest AND nearest count together (closeness-weight).")
        .defaultValue(SortBy.Both)
        .build());

    private final Setting<Integer> closenessWeight = sgGeneral.add(new IntSetting.Builder()
        .name("closeness-weight")
        .description("Both: how much being near counts against being recent, in percent. 50 = equal, 100 = only distance, 0 = only time.")
        .defaultValue(50)
        .range(0, 100)
        .sliderRange(0, 100)
        .visible(() -> sortBy.get() == SortBy.Both)
        .build());

    private final Setting<Double> nearRange = sgGeneral.add(new DoubleSetting.Builder()
        .name("near-range")
        .description("Both: this many blocks away counts as fully far (as old as keep-seconds counts as fully old).")
        .defaultValue(32)
        .min(1)
        .sliderRange(4, 128)
        .visible(() -> sortBy.get() == SortBy.Both)
        .build());

    private final Setting<String> search = sgGeneral.add(new meteordevelopment.meteorclient.settings.StringSetting.Builder()
        .name("search")
        .description("Only list sounds whose id or channel contains this (both lists; a regex works too). Doesn't change what's recorded. Empty = everything.")
        .defaultValue("")
        .build());

    private final Map<String, Heard> recent = new LinkedHashMap<>();
    private final List<Heard> stream = new ArrayList<>();
    private final Map<String, Long> chatAt = new java.util.HashMap<>();
    private String filterKey;
    private List<Pattern> ignoreP = List.of(), onlyP = List.of();

    public SoundListener() {
        super(ReachThroughAddon.CATEGORY, "sound-listener",
            "Lists every sound you hear (id, channel, pitch, distance, repeats) in the Sound Listener HUD element, and optionally in chat or a log file.");
    }

    @Override
    public void onActivate() {
        recent.clear();
        stream.clear();
    }

    // LOWEST: after Sound Reducer and others, so we know whether it was muted.
    @EventHandler(priority = EventPriority.LOWEST)
    private void onSound(PlaySoundEvent event) {
        SoundInstance s = event.sound;
        if (s == null) return;
        String id;
        SoundSource source;
        try {
            id = s.getIdentifier().toString();
            source = s.getSource();
        } catch (Throwable t) {
            return;
        }
        if (ignoreUi.get() && source == SoundSource.UI) return;
        if (!passes(id)) return;
        float vol = s instanceof AbstractSoundInstanceAccessor a ? a.reachthrough$getVolume() : 1f;
        float pitch = s instanceof AbstractSoundInstanceAccessor a ? a.reachthrough$getPitch() : 1f;
        double dist = -1, sx = Double.NaN, sy = Double.NaN, sz = Double.NaN;
        if (!s.isRelative() && s.getAttenuation() != SoundInstance.Attenuation.NONE && mc.player != null) {
            dist = Math.sqrt(mc.player.distanceToSqr(s.getX(), s.getY(), s.getZ()));
            if (maxDistance.get() > 0 && dist > maxDistance.get()) return;
            sx = s.getX(); sy = s.getY(); sz = s.getZ();
        }
        long now = System.currentTimeMillis();
        String src = source.getName();
        boolean cancelled = event.isCancelled();
        if (groupRepeats.get()) {
            Heard old = recent.remove(id);
            recent.put(id, new Heard(id, src, vol, pitch, dist, now, old == null ? 1 : old.count() + 1, cancelled, sx, sy, sz));
        } else {
            stream.add(new Heard(id, src, vol, pitch, dist, now, 1, cancelled, sx, sy, sz));
            if (stream.size() > 200) stream.remove(0);
        }
        String line = describe(new Heard(id, src, vol, pitch, dist, now, 1, cancelled, sx, sy, sz), now, false);
        if (chat.get()) {
            Long last = chatAt.put(id, now);
            if (last == null || now - last > 1000) info("%s", line);
        }
        if (logFile.get()) log(line);
    }

    private boolean passes(String id) {
        String key = ignore.get() + "|" + only.get();
        if (!key.equals(filterKey)) {
            filterKey = key;
            ignoreP = compile(ignore.get());
            onlyP = compile(only.get());
        }
        for (Pattern p : ignoreP) if (p.matcher(id).find()) return false;
        if (onlyP.isEmpty()) return true;
        for (Pattern p : onlyP) if (p.matcher(id).find()) return true;
        return false;
    }

    private static List<Pattern> compile(List<String> lines) {
        List<Pattern> out = new ArrayList<>();
        for (String l : lines) {
            String t = l.strip();
            if (t.isEmpty()) continue;
            try {
                out.add(Pattern.compile(t, Pattern.CASE_INSENSITIVE));
            } catch (PatternSyntaxException e) {
                out.add(Pattern.compile(Pattern.quote(t), Pattern.CASE_INSENSITIVE));
            }
        }
        return out;
    }

    private String describe(Heard h, long now, boolean forHud) {
        StringBuilder sb = new StringBuilder(showNamespace.get() || !h.id().startsWith("minecraft:") ? h.id() : h.id().substring(10));
        if (forHud && h.count() > 1) sb.append(" x").append(h.count());
        List<String> extra = new ArrayList<>();
        if (showCategory.get()) extra.add(h.source());
        if (showVolume.get()) extra.add("vol " + fmt(h.volume()));
        if (showPitch.get()) extra.add("pitch " + fmt(h.pitch()));
        if (showDistance.get()) extra.add(h.distance() < 0 ? "here" : fmt(forHud ? liveDistance(h) : h.distance()) + "m");
        if (forHud && showAge.get()) extra.add(fmt((now - h.at()) / 1000.0) + "s ago");
        if (h.cancelled()) extra.add("muted");
        if (!extra.isEmpty()) sb.append("  ").append(String.join(" · ", extra));
        return sb.toString();
    }

    private static String fmt(double v) {
        if (v >= 10) return String.format(Locale.ROOT, "%.0f", v);
        return String.format(Locale.ROOT, "%.2f", v).replaceAll("(\\.\\d*?)0+$", "$1").replaceAll("\\.$", "");
    }

    private static final Path LOG = FabricLoader.getInstance().getGameDir().resolve("mining-master").resolve("sound-log.txt");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");

    private static void log(String line) {
        try {
            Files.createDirectories(LOG.getParent());
            Files.writeString(LOG, LocalTime.now().format(TIME) + "  " + line + "\n", StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) {
            // best effort
        }
    }

    private static final Color FRESH = new Color(255, 255, 255), OLD = new Color(150, 150, 150), MUTED = new Color(255, 110, 110);

    /** How far the sound's spot is from you now (the distance when heard if you're not in a world). */
    private double liveDistance(Heard h) {
        if (!h.placed() || mc.player == null) return h.distance();
        return Math.sqrt(mc.player.distanceToSqr(h.x(), h.y(), h.z()));
    }

    private String searchKey;
    private Pattern searchP;

    private boolean matchesSearch(Heard h) {
        String q = search.get().strip();
        if (q.isEmpty()) return true;
        if (!q.equals(searchKey)) {
            searchKey = q;
            try {
                searchP = Pattern.compile(q, Pattern.CASE_INSENSITIVE);
            } catch (PatternSyntaxException e) {
                searchP = Pattern.compile(Pattern.quote(q), Pattern.CASE_INSENSITIVE);
            }
        }
        return searchP.matcher(h.id()).find() || searchP.matcher(h.source()).find();
    }

    /** Sounds not placed in the world (UI, music...) play right at you: distance 0. */
    private double near(Heard h) {
        return h.placed() ? liveDistance(h) : 0;
    }

    /** For the Sound Listener HUD element. */
    public List<StatusHud.Line> hudLines() {
        long now = System.currentTimeMillis(), keep = keepSeconds.get() * 1000L;
        recent.values().removeIf(h -> now - h.at() > keep);
        stream.removeIf(h -> now - h.at() > keep);
        List<Heard> list = new ArrayList<>(groupRepeats.get() ? recent.values() : stream);
        list.removeIf(h -> !matchesSearch(h));
        SortBy by = sortBy.get();
        switch (by) {
            case Recent -> list.sort(java.util.Comparator.comparingLong(Heard::at).reversed());
            case Closest -> list.sort(java.util.Comparator.<Heard>comparingDouble(this::near).thenComparing(java.util.Comparator.comparingLong(Heard::at).reversed()));
            case Both -> {
                double w = closenessWeight.get() / 100.0, range = Math.max(1, nearRange.get()), span = Math.max(1, keep);
                // 0 = brand new and right here; 1 = as old as keep-seconds and near-range away
                list.sort(java.util.Comparator.comparingDouble(h ->
                    w * Math.min(1, near(h) / range) + (1 - w) * Math.min(1, (now - h.at()) / span)));
            }
        }
        String q = search.get().strip();
        String head = switch (by) {
            case Recent -> "Sounds (newest first)";
            case Closest -> "Sounds (nearest first)";
            case Both -> "Sounds (newest + nearest)";
        };
        List<StatusHud.Line> out = new ArrayList<>();
        out.add(new StatusHud.Line(head + (q.isEmpty() ? "" : "  [" + q + "]"), StatusHud.WARN));
        int n = 0;
        for (Heard h : list) {
            if (n++ >= maxLines.get()) break;
            out.add(line(h, now));
        }
        if (n == 0) out.add(new StatusHud.Line(q.isEmpty() ? "(nothing yet)" : "(no match)", StatusHud.OFF));
        return out;
    }

    private StatusHud.Line line(Heard h, long now) {
        Color c = h.cancelled() ? MUTED : now - h.at() < 1000 ? FRESH : OLD;
        return new StatusHud.Line(describe(h, now, true), c);
    }
}
