package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.Notices;
import com.sacdj.reachthrough.ReachThroughAddon;
import com.sacdj.reachthrough.ServerInfo;
import com.sacdj.reachthrough.mixin.AbstractSoundInstanceAccessor;
import meteordevelopment.meteorclient.events.meteor.KeyInputEvent;
import meteordevelopment.meteorclient.events.meteor.MouseClickEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.PlaySoundEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.KeybindSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.StringSetting;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import meteordevelopment.meteorclient.utils.misc.input.KeyAction;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Horn Player: plays songs on the Mining Masters instruments (the Goat Horn artifact, anything with
 * hypercube:instrument). Left click plays a note whose pitch is set by how far up or down you look:
 * pitch = 1 - angle / 90 (straight up = 2.0, level = 1.0, 45° down = 0.5; past 45° down it wraps). Pitch is linear
 * in the angle but notes are not, which is why the low notes sit close together looking down.
 * <p>
 * So every note has an exact angle, half steps and fine tuning included. Clicks that heard a note block sound
 * refine the line (mining-master/horn-notes.txt).
 * <p>
 * Songs: the {@code notes} setting, or a file in mining-master/songs/: .txt (the same notes, # comments) or .nbs
 * (Note Block Studio; one note at a time, the highest of each chord by default).
 * Notes: 0-24 (12 = pitch 1.0 = F#4) or names like F#4, Bb3, C5; - is a rest.
 */
@Works(Works.Where.MiningMasters)
public class HornPlayer extends Module {
    public enum Late { Skip, Wait }
    public enum Chord { Highest, Lowest, FirstLayer }

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgSong = settings.createGroup("Song");
    private final SettingGroup sgLearn = settings.createGroup("Learn");

    private final Setting<Keybind> playKey = sgGeneral.add(new KeybindSetting.Builder()
        .name("play-key")
        .description("Play the song, or stop it. Hold the instrument in your main hand.")
        .defaultValue(Keybind.none())
        .build());

    private final Setting<Integer> cooldown = sgGeneral.add(new IntSetting.Builder()
        .name("click-cooldown-ms")
        .description("Least time between two notes. Faster than the instrument's own cooldown and notes go silent.")
        .defaultValue(300)
        .range(50, 5000)
        .sliderRange(50, 1000)
        .build());

    private final Setting<Boolean> noInteract = sgGeneral.add(new BoolSetting.Builder()
        .name("no-interact")
        .description("The instrument only plays when you punch air. If a block or someone is in reach where a note points, turn sideways to where there's only air (the note's up/down angle stays).")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> moveCamera = sgGeneral.add(new BoolSetting.Builder()
        .name("move-camera")
        .description("Turn your camera to each note's angle. Off: only the server sees the angle, your view stays put.")
        .defaultValue(false)
        .build());

    private final Setting<Boolean> showPlaying = sgGeneral.add(new BoolSetting.Builder()
        .name("show-playing")
        .description("Show the song, the note and how far along it is above the hotbar while it plays.")
        .defaultValue(true)
        .build());

    private final Setting<String> songFile = sgSong.add(new StringSetting.Builder()
        .name("song-file")
        .description("A file in mining-master/songs/ (.nbs or .txt; the extension can be left out). Empty: play the notes setting. .horn lists the files.")
        .defaultValue("")
        .build());

    private final Setting<String> notes = sgSong.add(new StringSetting.Builder()
        .name("notes")
        .description("Notes split by spaces: 0-24 (12 = F#4) or names like F#4, Bb3, C5, with - for a rest. One per step-ms.")
        .defaultValue("F#4 G#4 A#4 B4 C#5 D#5 F5 F#5")
        .build());

    private final Setting<Integer> stepMs = sgSong.add(new IntSetting.Builder()
        .name("step-ms")
        .description("Time per note in the notes setting and .txt files.")
        .defaultValue(400)
        .range(50, 5000)
        .sliderRange(100, 2000)
        .build());

    private final Setting<Double> speed = sgSong.add(new DoubleSetting.Builder()
        .name("speed")
        .description("Song speed (1 = as written).")
        .defaultValue(1)
        .range(0.1, 4)
        .sliderRange(0.25, 2)
        .build());

    private final Setting<Integer> transpose = sgSong.add(new IntSetting.Builder()
        .name("transpose")
        .description("Move every note up or down by this many half steps.")
        .defaultValue(0)
        .range(-24, 24)
        .sliderRange(-12, 12)
        .build());

    private final Setting<Boolean> foldOctaves = sgSong.add(new BoolSetting.Builder()
        .name("fold-octaves")
        .description("Notes outside the instrument's two octaves move by whole octaves until they fit. Off: they're left out.")
        .defaultValue(true)
        .build());

    private final Setting<Late> late = sgSong.add(new EnumSetting.Builder<Late>()
        .name("too-fast-notes")
        .description("A note that comes before the cooldown is over. Skip = leave it out (the song keeps its tempo). Wait = play it late (every note, slower).")
        .defaultValue(Late.Skip)
        .build());

    private final Setting<Chord> chord = sgSong.add(new EnumSetting.Builder<Chord>()
        .name("chords")
        .description(".nbs notes that sound together: which one is played (one note at a time).")
        .defaultValue(Chord.Highest)
        .build());

    private final Setting<Boolean> loop = sgSong.add(new BoolSetting.Builder()
        .name("loop")
        .description("Start the song again when it ends.")
        .defaultValue(false)
        .build());

    private final Setting<Boolean> learn = sgLearn.add(new BoolSetting.Builder()
        .name("learn-from-clicks")
        .description("Every click with the instrument checks which pitch came back, to keep the angle to pitch line exact.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> chatHeard = sgLearn.add(new BoolSetting.Builder()
        .name("say-heard-notes")
        .description("Say in chat which angle gave which note (for checking).")
        .defaultValue(false)
        .build());

    private static final Path DIR = FabricLoader.getInstance().getGameDir().resolve("mining-master");
    private static final Path LEARNED = DIR.resolve("horn-notes.txt");
    public static final Path SONGS = DIR.resolve("songs");
    private static final String NOTE_SOUND = "note_block";
    /** pitch = INTERCEPT - angle * SLOPE, measured on the plot; refined from your clicks. */
    private static final double SLOPE0 = 1.0 / 90, INTERCEPT0 = 1.0;
    private static final float UP = -90f;

    private record Heard(float angle, float pitch) {}
    /** One note of a song: when (ms from the start) and which (0-24, fractions = fine tuning). */
    private record Note(long at, double note) {}

    private final List<Heard> heard = new ArrayList<>();
    private boolean loaded;
    private double slope = SLOPE0, intercept = INTERCEPT0;

    private float pendingAngle;
    private long pendingAt;
    private boolean pending, ourClick;
    private long lastClick;

    private boolean playing;
    private String songName = "";
    private List<Note> song = List.of();
    private int index;
    private long startedAt, shift;

    public HornPlayer() {
        super(ReachThroughAddon.CATEGORY, "horn-player", "Plays songs on the Goat Horn (and other instruments): each note at its exact look angle. Notes, .txt or Note Block Studio .nbs files.", "instrument", "goat-horn", "noteblock");
    }

    @Override
    public void onActivate() {
        load();
        playing = pending = false;
    }

    @Override
    public void onDeactivate() {
        playing = pending = false;
    }

    // ---- notes and angles ----

    public static double pitchOf(double note) { return Math.pow(2, (note - 12) / 12.0); }

    /** The look angle that plays this pitch, or NaN if no angle does. */
    private float angleFor(double pitch) {
        double a = (intercept - pitch) / slope;
        if (a < UP - 0.5 || a > maxAngle() + 0.5) return Float.NaN;
        return (float) Math.max(UP, Math.min(maxAngle(), a));
    }

    private double maxAngle() { return (intercept - 0.5) / slope; }

    private static final Pattern NAME = Pattern.compile("(?i)([a-g])([#b♯♭]?)(-?\\d)");
    private static final int[] PC = {9, 11, 0, 2, 4, 5, 7}; // a b c d e f g

    /** "12", "F#4", "Bb3" → 0-24 (F#3 = 0), else null. */
    public static Double parseNote(String s) {
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException ignored) {}
        Matcher m = NAME.matcher(s);
        if (!m.matches()) return null;
        int pc = PC[Character.toLowerCase(m.group(1).charAt(0)) - 'a'];
        String acc = m.group(2);
        if (acc.equals("#") || acc.equals("♯")) pc++;
        else if (acc.equalsIgnoreCase("b") || acc.equals("♭")) pc--;
        int midi = 12 * (Integer.parseInt(m.group(3)) + 1) + pc;
        return (double) (midi - 54); // F#3 = midi 54
    }

    private static final String[] NAMES = {"F#", "G", "G#", "A", "A#", "B", "C", "C#", "D", "D#", "E", "F"};

    public static String noteName(double note) {
        int n = (int) Math.round(note);
        return NAMES[Math.floorMod(n, 12)] + (Math.floorDiv(n + 54, 12) - 1);
    }

    /** Transposed, folded into 0-24, or NaN if it can't be played. */
    private double fit(double note) {
        note += transpose.get();
        if (foldOctaves.get()) {
            while (note < -0.001) note += 12;
            while (note > 24.001) note -= 12;
        }
        return note < -0.001 || note > 24.001 ? Double.NaN : note;
    }

    // ---- the instrument ----

    private static boolean instrument(ItemStack st) {
        if (st == null || st.isEmpty()) return false;
        var data = st.get(DataComponents.CUSTOM_DATA);
        return data != null && !data.isEmpty() && data.copyTag().getCompoundOrEmpty("PublicBukkitValues").contains("hypercube:instrument");
    }

    private boolean holding() { return mc.player != null && instrument(mc.player.getMainHandItem()); }

    // ---- keys ----

    @EventHandler
    private void onKey(KeyInputEvent e) {
        if (mc.gui.screen() == null && e.action == KeyAction.Press && playKey.get().matches(e.input)) togglePlay();
    }

    @EventHandler
    private void onMouse(MouseClickEvent e) {
        if (mc.gui.screen() == null && e.action == KeyAction.Press && playKey.get().matches(e.input)) togglePlay();
    }

    public void togglePlay() {
        if (playing) { stop("Stopped."); return; }
        if (!ServerInfo.onPlot()) { Notices.warn(this, "Only on the Mining Masters plot."); return; }
        if (!holding()) { Notices.warn(this, "Hold an instrument (the Goat Horn) in your main hand."); return; }
        if (!loadSong()) return;
        if (song.isEmpty()) { Notices.warn(this, "%s has no notes it can play.", songName); return; }
        index = 0;
        shift = 0;
        startedAt = System.currentTimeMillis();
        playing = true;
        Notices.info(this, "Playing %s (%d notes).", songName, song.size());
    }

    private void stop(String why) {
        playing = false;
        Notices.info(this, "%s", why);
    }

    // ---- songs ----

    private boolean loadSong() {
        String f = songFile.get().trim();
        try {
            if (f.isEmpty()) {
                songName = "the notes setting";
                song = fromText(notes.get());
                return true;
            }
            Path p = findSong(f);
            if (p == null) { Notices.warn(this, "No song \"%s\" in mining-master/songs/.", f); return false; }
            songName = p.getFileName().toString();
            song = p.toString().toLowerCase(Locale.ROOT).endsWith(".nbs") ? fromNbs(Files.readAllBytes(p)) : fromText(Files.readString(p, StandardCharsets.UTF_8));
            return true;
        } catch (IOException | RuntimeException ex) {
            Notices.warn(this, "Couldn't read %s: %s", f.isEmpty() ? "the notes" : f, String.valueOf(ex.getMessage()));
            return false;
        }
    }

    private static Path findSong(String name) {
        Path p = SONGS.resolve(name).normalize();
        if (!p.startsWith(SONGS)) return null;
        if (Files.isRegularFile(p)) return p;
        for (String ext : new String[] {".nbs", ".txt"}) {
            Path q = p.resolveSibling(p.getFileName() + ext);
            if (Files.isRegularFile(q)) return q;
        }
        return null;
    }

    /** The files in mining-master/songs/ (creates the folder). */
    public static List<String> songFiles() {
        try {
            Files.createDirectories(SONGS);
            try (Stream<Path> s = Files.list(SONGS)) {
                return s.map(p -> p.getFileName().toString()).filter(n -> n.endsWith(".nbs") || n.endsWith(".txt")).sorted().toList();
            }
        } catch (IOException e) {
            return List.of();
        }
    }

    public void setSong(String file) { songFile.set(file); }

    private List<Note> fromText(String text) {
        List<Note> out = new ArrayList<>();
        long t = 0;
        for (String line : text.split("\\R")) {
            // a # right after a note letter is a sharp, any other # starts a comment
            int hash = line.indexOf('#');
            while (hash > 0 && Character.isLetter(line.charAt(hash - 1))) hash = line.indexOf('#', hash + 1);
            if (hash >= 0) line = line.substring(0, hash);
            for (String s : line.trim().split("\\s+")) {
                if (s.isEmpty()) continue;
                if (!s.equals("-")) {
                    Double n = parseNote(s);
                    if (n == null) throw new IllegalArgumentException("not a note: " + s);
                    double f = fit(n);
                    if (!Double.isNaN(f)) out.add(new Note(t, f));
                }
                t += stepMs.get();
            }
        }
        return out;
    }

    /** Note Block Studio .nbs, the old format and the new one (version 1-5). */
    private List<Note> fromNbs(byte[] bytes) {
        ByteBuffer b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        int first = b.getShort() & 0xFFFF;
        int version = 0;
        if (first == 0) {
            version = b.get();
            b.get(); // vanilla instrument count
            if (version >= 3) b.getShort(); // length
        }
        b.getShort(); // layer count
        for (int i = 0; i < 4; i++) skipString(b); // name, author, original author, description
        double ticksPerSecond = (b.getShort() & 0xFFFF) / 100.0;
        if (ticksPerSecond <= 0) ticksPerSecond = 10;
        b.get(); b.get(); b.get(); // auto-save, its minutes, time signature
        b.getInt(); b.getInt(); b.getInt(); b.getInt(); b.getInt(); // minutes, clicks, blocks added, removed
        skipString(b); // midi file name
        if (version >= 4) { b.get(); b.get(); b.getShort(); } // loop, loop count, loop start

        List<Note> out = new ArrayList<>();
        int tick = -1;
        while (b.remaining() >= 2) {
            int jump = b.getShort() & 0xFFFF;
            if (jump == 0) break;
            tick += jump;
            double pick = Double.NaN;
            boolean firstOne = true;
            while (true) {
                int lj = b.getShort() & 0xFFFF;
                if (lj == 0) break;
                b.get(); // instrument
                int key = b.get() & 0xFF;
                int cents = 0;
                if (version >= 4) { b.get(); b.get(); cents = b.getShort(); }
                double n = fit(key - 33 + cents / 100.0); // key 33 = F#3
                if (Double.isNaN(n)) continue;
                if (Double.isNaN(pick)) pick = n;
                else if (chord.get() == Chord.Highest) pick = Math.max(pick, n);
                else if (chord.get() == Chord.Lowest) pick = Math.min(pick, n);
                else if (firstOne) pick = n;
                firstOne = false;
            }
            if (!Double.isNaN(pick)) out.add(new Note(Math.round(tick * 1000 / ticksPerSecond), pick));
        }
        return out;
    }

    private static void skipString(ByteBuffer b) {
        int len = b.getInt();
        b.position(b.position() + len);
    }

    // ---- playing ----

    @EventHandler
    private void onTick(TickEvent.Post e) {
        if (!playing || mc.player == null) return;
        if (!holding()) { stop("Stopped: no instrument in your main hand."); return; }
        if (!ServerInfo.onPlot()) { stop("Stopped: left the plot."); return; }
        long now = System.currentTimeMillis();
        if (now < startedAt) return; // the pause before a loop starts again
        long songTime = (long) ((now - startedAt) * speed.get()) - shift;
        if (index >= song.size()) {
            if (loop.get()) {
                index = 0;
                shift = 0;
                startedAt = now + Math.max(cooldown.get(), stepMs.get());
                return;
            }
            stop("Song done.");
            return;
        }
        if (songTime < song.get(index).at()) return;
        if (now - lastClick < cooldown.get()) return;
        // Skip: of the notes already due, play the newest. Wait: play the next one and let the rest wait as long.
        if (late.get() == Late.Skip) while (index + 1 < song.size() && song.get(index + 1).at() <= songTime) index++;
        Note n = song.get(index++);
        if (late.get() == Late.Wait) shift += songTime - n.at();
        float a = angleFor(pitchOf(n.note()));
        if (!Float.isNaN(a)) click(a);
        if (showPlaying.get()) Notices.overlay(this, String.format(Locale.ROOT, "♪ %s  %s  %d/%d", songName, noteName(n.note()), index, song.size()));
    }

    /** Look at this pitch angle (server side, or the camera too) and left click the air. */
    private void click(float angle) {
        lastClick = System.currentTimeMillis();
        float yaw = mc.player.getYRot();
        if (noInteract.get()) {
            Float free = airYaw(yaw, angle);
            if (free == null) {
                Notices.warn(this, "No air to punch at %.0f° (blocks or players all around in reach): note left out.", angle);
                return;
            }
            yaw = free;
        }
        float y = yaw;
        if (moveCamera.get()) {
            mc.player.setYRot(y);
            mc.player.setXRot(angle);
            punch(angle);
        } else {
            Rotations.rotate(y, angle, 100, () -> punch(angle));
        }
    }

    /** The yaw nearest to this one where looking at this pitch hits nothing in reach, or null if every way does. */
    private Float airYaw(float yaw, float pitch) {
        if (air(yaw, pitch)) return yaw;
        for (int d = 10; d <= 180; d += 10) {
            if (air(yaw + d, pitch)) return yaw + d;
            if (air(yaw - d, pitch)) return yaw - d;
        }
        return null;
    }

    /** Nothing (block or entity) along this look within reach, with a margin. */
    private boolean air(float yaw, float pitch) {
        var eye = mc.player.getEyePosition();
        double reach = Math.max(mc.player.blockInteractionRange(), mc.player.entityInteractionRange()) + 1;
        double p = Math.toRadians(pitch), yw = Math.toRadians(yaw);
        var dir = new net.minecraft.world.phys.Vec3(-Math.sin(yw) * Math.cos(p), -Math.sin(p), Math.cos(yw) * Math.cos(p));
        var end = eye.add(dir.scale(reach));
        var hit = mc.level.clip(new net.minecraft.world.level.ClipContext(eye, end,
            net.minecraft.world.level.ClipContext.Block.OUTLINE, net.minecraft.world.level.ClipContext.Fluid.NONE, mc.player));
        if (hit.getType() != net.minecraft.world.phys.HitResult.Type.MISS) return false;
        var box = mc.player.getBoundingBox().expandTowards(dir.scale(reach)).inflate(1);
        for (var en : mc.level.getEntities(mc.player, box, x -> !x.isSpectator() && x.isPickable())) {
            if (en.getBoundingBox().inflate(en.getPickRadius() + 0.3).clip(eye, end).isPresent()) return false;
        }
        return true;
    }

    private void punch(float angle) {
        if (mc.player == null) return;
        ourClick = true;
        pendingAngle = angle;
        // what a left click on air does in 26.3: the swing, then the punch packet
        mc.player.swing(InteractionHand.MAIN_HAND, mc.player.getMainHandItem().getAttackAnimation(), false);
        mc.player.connection.send(ServerboundPunchPacket.INSTANCE);
        ourClick = false;
    }

    // ---- learning ----

    @EventHandler
    private void onSend(PacketEvent.Send e) {
        if (!(e.packet instanceof ServerboundPunchPacket) || !holding()) return;
        if (!ourClick) pendingAngle = mc.player.getXRot();
        pending = true;
        pendingAt = System.currentTimeMillis();
    }

    @EventHandler(priority = EventPriority.LOWEST)
    private void onSound(PlaySoundEvent e) {
        if (!pending || mc.player == null || e.sound == null) return;
        if (System.currentTimeMillis() - pendingAt > 1000) { pending = false; return; }
        SoundInstance s = e.sound;
        String id;
        try {
            id = s.getIdentifier().toString();
        } catch (Throwable t) {
            return;
        }
        if (!id.contains(NOTE_SOUND)) return; // footsteps and the like
        if (!s.isRelative() && mc.player.distanceToSqr(s.getX(), s.getY(), s.getZ()) > 4 * 4) return;
        float pitch = s instanceof AbstractSoundInstanceAccessor a ? a.reachthrough$getPitch() : 1f;
        pending = false;
        if (chatHeard.get()) info("%.1f° → %s (pitch %.3f)", pendingAngle, noteName(12 + 12 * Math.log(pitch) / Math.log(2)), pitch);
        if (!learn.get()) return;
        // only the straight part of the line: past where it reaches 0.5 the pitch wraps around
        if (pendingAngle < UP || pendingAngle > maxAngle() || pitch <= 0.5f || pitch >= 2f) return;
        float at = pendingAngle;
        heard.removeIf(o -> Math.round(o.angle() * 10) == Math.round(at * 10));
        heard.add(new Heard(at, pitch));
        refit();
        save();
    }

    /** Least squares line through what was heard; the measured one until there's enough of a spread. */
    private void refit() {
        slope = SLOPE0;
        intercept = INTERCEPT0;
        if (heard.size() < 5) return;
        double n = heard.size(), sx = 0, sy = 0, sxx = 0, sxy = 0;
        float lo = Float.MAX_VALUE, hi = -Float.MAX_VALUE;
        for (Heard h : heard) {
            sx += h.angle(); sy += h.pitch(); sxx += (double) h.angle() * h.angle(); sxy += (double) h.angle() * h.pitch();
            lo = Math.min(lo, h.angle()); hi = Math.max(hi, h.angle());
        }
        double d = n * sxx - sx * sx;
        if (hi - lo < 20 || d == 0) return;
        double m = (n * sxy - sx * sy) / d; // pitch per degree (negative)
        double c = (sy - m * sx) / n;
        // far from the measured line = bad data: keep the measured one
        if (Math.abs(-m - SLOPE0) > SLOPE0 * 0.2 || Math.abs(c - INTERCEPT0) > 0.1) return;
        slope = -m;
        intercept = c;
    }

    private void load() {
        if (loaded) return;
        loaded = true;
        try {
            if (Files.exists(LEARNED)) {
                for (String line : Files.readAllLines(LEARNED, StandardCharsets.UTF_8)) {
                    if (line.isBlank() || line.startsWith("#")) continue;
                    String[] p = line.trim().split("\\s+");
                    if (p.length < 3) continue;
                    // "angle pitch sound", or the first version's "angle note pitch sound"
                    String sound = p[p.length - 1];
                    float angle = Float.parseFloat(p[0]);
                    float pitch = Float.parseFloat(p.length >= 4 ? p[2] : p[1]);
                    if (!sound.contains(NOTE_SOUND) || angle < UP || angle > 45 || pitch <= 0.5f || pitch >= 2f) continue;
                    heard.add(new Heard(angle, pitch));
                }
            }
        } catch (IOException | RuntimeException ex) {
            Notices.warn(this, "Couldn't read %s: %s", LEARNED.getFileName(), String.valueOf(ex.getMessage()));
        }
        refit();
    }

    private void save() {
        StringBuilder sb = new StringBuilder("# angle pitch sound   (angle: -90 = straight up, 90 = straight down)\n");
        List<Heard> sorted = new ArrayList<>(heard);
        sorted.sort((a, b) -> Float.compare(a.angle(), b.angle()));
        for (Heard h : sorted) sb.append(String.format(Locale.ROOT, "%.1f %.4f minecraft:block.note_block%n", h.angle(), h.pitch()));
        try {
            Files.createDirectories(DIR);
            Files.writeString(LEARNED, sb.toString(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            Notices.warn(this, "Couldn't save %s: %s", LEARNED.getFileName(), String.valueOf(ex.getMessage()));
        }
    }

    /** For .horn: the line in use. */
    public String lineInfo() {
        load();
        return String.format(Locale.ROOT, "pitch = %.4f - angle × %.5f (%d clicks learned): F#5 at %.1f°, F#4 at %.1f°, F#3 at %.1f°",
            intercept, slope, heard.size(), (intercept - 2) / slope, (intercept - 1) / slope, maxAngle());
    }
}
