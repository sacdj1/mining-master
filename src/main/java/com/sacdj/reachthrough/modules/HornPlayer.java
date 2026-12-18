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
@Works(Works.Where.DiamondFire)
public class HornPlayer extends Module {
    public enum Late { Skip, Wait }
    public enum Chord { Highest, Lowest, FirstLayer }

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgSong = settings.createGroup("Song");
    private final SettingGroup sgLearn = settings.createGroup("Learn");

    private final Setting<Keybind> playKey = sgGeneral.add(new KeybindSetting.Builder()
        .name("play-key")
        .description("Play the song, or stop it. The instrument can be anywhere in your hotbar (find-in-hotbar).")
        .defaultValue(Keybind.none())
        .build());

    private final Setting<Integer> cooldown = sgGeneral.add(new IntSetting.Builder()
        .name("click-cooldown-ms")
        .description("Least time between two notes (safety-margin-ms is added on top). Faster than the instrument's own cooldown and notes go silent: the Goat Horn plays at 250 ms, not at 225 (measured). The Horn Calibrator finds it to 5 ms.")
        .defaultValue(250)
        .range(50, 5000)
        .sliderRange(50, 1000)
        .build());

    private final Setting<Integer> margin = sgGeneral.add(new IntSetting.Builder()
        .name("safety-margin-ms")
        .description("Added to the cooldown for lag (once, everywhere: waiting between notes and slow-to-fit). Lower = faster songs, higher = fewer silent notes on a laggy connection.")
        .defaultValue(10)
        .range(0, 200)
        .sliderRange(0, 60)
        .build());

    private final Setting<Integer> lookBack = sgGeneral.add(new IntSetting.Builder()
        .name("look-back-ticks")
        .description("Ticks after a note before your real look is sent back to the server (it reads the note's angle a moment after the click). Too low and notes play at your look instead; the Horn Calibrator tests this.")
        .defaultValue(2)
        .range(0, 5)
        .sliderRange(0, 5)
        .build());

    private final Setting<Boolean> pauseInMenus = sgGeneral.add(new BoolSetting.Builder()
        .name("pause-in-menus")
        .description("With a menu open and the instrument not in your hand, the song waits until you close it (find-in-hotbar can't swap items in a menu). Off: those notes are left out.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> noCooldown = sgGeneral.add(new BoolSetting.Builder()
        .name("no-cooldown")
        .description("Don't wait between notes: every note goes out when the song says. The server still has the instrument's own cooldown, so notes that come too soon stay silent.")
        .defaultValue(false)
        .build());

    private final Setting<Boolean> autoCooldown = sgGeneral.add(new BoolSetting.Builder()
        .name("auto-cooldown")
        .description("Never wait less than the instrument's own cooldown (the overlay on it, timed each note), and when a note still goes silent for coming too soon, wait a little longer from then on.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> background = sgGeneral.add(new BoolSetting.Builder()
        .name("find-in-hotbar")
        .description("No need to hold the instrument: it's found in your hotbar, and for each note it's in your hand only for that moment, then you're back on your item (play while doing other things). Off: you have to hold it.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> noInteract = sgGeneral.add(new BoolSetting.Builder()
        .name("no-interact")
        .description("Never punch a player or other mob: if someone is in reach where a note points, turn sideways until nobody is (the up/down angle stays). Blocks don't matter.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> autoTranspose = sgSong.add(new BoolSetting.Builder()
        .name("auto-transpose")
        .description("If lowest-angle is set (the Horn Calibrator measures it), move a song up before it starts (alone, not with a band) just enough that its lowest note is at or above that angle.")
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
        .description("Notes split by spaces: 0-24 (12 = F#4) or names like F#4, Bb3, C5; - is a rest; E4*2 lasts two beats. One beat = step-ms.")
        .defaultValue("F#4 G#4 A#4 B4 C#5 D#5 F5 F#5")
        .build());

    private final Setting<Integer> stepMs = sgSong.add(new IntSetting.Builder()
        .name("step-ms")
        .description("Time per beat in the notes setting and .txt files (a .txt can set its own with a line \"@step 400\").")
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
        .description("A note that comes before the cooldown is over (rare with slow-to-fit). Wait = play it a little late, every note plays. Skip = leave it out, the song keeps its tempo.")
        .defaultValue(Late.Wait)
        .build());

    private final Setting<Chord> chord = sgSong.add(new EnumSetting.Builder<Chord>()
        .name("chords")
        .description(".nbs notes that sound together: which one is played (one note at a time).")
        .defaultValue(Chord.Highest)
        .build());

    private final Setting<Boolean> fillGaps = sgSong.add(new BoolSetting.Builder()
        .name("fill-gaps")
        .description(".nbs songs: where the part you play rests, also play the highest note the other parts play there (the accompaniment between melody notes), if it fits without slowing the song more. Not in a band: the others play those parts.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> slowToFit = sgSong.add(new BoolSetting.Builder()
        .name("slow-to-fit")
        .description("If notes of the part you play come closer together than the instrument's cooldown, slow the whole song down just enough that every note plays.")
        .defaultValue(true)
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

    private final Setting<Double> lowestAngle = sgLearn.add(new DoubleSetting.Builder()
        .name("lowest-angle")
        .description("How far down (degrees) notes still play; lower notes play an octave up. 45 = all the way (no limit). Measured by the Horn Calibrator (Mining Master Dev).")
        .defaultValue(45)
        .range(0, 45)
        .sliderRange(0, 45)
        .decimalPlaces(1)
        .build());

    private final Setting<Boolean> chatHeard = sgLearn.add(new BoolSetting.Builder()
        .name("say-heard-notes")
        .description("Say in chat which angle gave which note (for checking).")
        .defaultValue(false)
        .build());

    private final SettingGroup sgBand = settings.createGroup("Play Together");

    private final Setting<List<String>> band = sgBand.add(new meteordevelopment.meteorclient.settings.StringListSetting.Builder()
        .name("band")
        .description("Players you play songs with (.horn band add <name>). When you start a song they get a private message and start it with you, each on the instrument they chose for that song. Only these players can start a song for you. Everyone needs the song file themselves.")
        .defaultValue(List.of())
        .build());

    private final Setting<Integer> countIn = sgBand.add(new IntSetting.Builder()
        .name("count-in-ms")
        .description("When you start a song for the band: how long everyone waits before the first note (time for the message to arrive).")
        .defaultValue(3000)
        .range(1000, 15000)
        .sliderRange(1000, 8000)
        .build());

    private final Setting<Integer> clockOffset = sgBand.add(new IntSetting.Builder()
        .name("clock-offset-ms")
        .description("Starts you this much later (or earlier, below 0) than the band, if your computer's clock is a little off from theirs.")
        .defaultValue(0)
        .range(-5000, 5000)
        .sliderRange(-1000, 1000)
        .build());

    private final Setting<Boolean> acceptBand = sgBand.add(new BoolSetting.Builder()
        .name("accept-band-starts")
        .description("Let the players in your band start and stop songs for you. Off: you only ever play what you start.")
        .defaultValue(true)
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

    /** Clicks still waiting for their sound, oldest first: the server's answer can come after the next click. */
    private record Click(float angle, long at, long gap, boolean ours) {}
    /** auto-cooldown: the gap that turned out to be needed (0 = none learned). */
    private long learnedCooldown;

    private long cooldownMs() {
        if (noCooldown.get()) return 0;
        if (!autoCooldown.get()) return cooldown.get() + margin.get();
        return Math.max(cooldown.get(), Math.max(learnedCooldown, measuredCooldown)) + margin.get();
    }

    /** How long the server's own cooldown on the instrument lasted last time (the overlay on it), 0 = not seen. */
    private long measuredCooldown, cdStart;
    private boolean cdWas;

    // ---- note log: mining-master/horn-log.txt, started fresh for every song ----

    private static final Path LOG = DIR.resolve("horn-log.txt");
    private long logStart;

    private void hlog(String fmt, Object... args) {
        try {
            String line = String.format(Locale.ROOT, "%7d  ", System.currentTimeMillis() - logStart) + String.format(Locale.ROOT, fmt, args) + "\n";
            Files.writeString(LOG, line, StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        } catch (IOException | RuntimeException ignored) {}
    }

    private void hlogStart() {
        logStart = System.currentTimeMillis();
        try {
            Files.createDirectories(DIR);
            Files.writeString(LOG, String.format(Locale.ROOT, "# %s: %d notes, speed %.2f, cooldown wait %d ms (setting %d, measured %d, learned %d), hotbar %s, no-interact %s, too-fast %s%n",
                songName, song.size(), speed(), cooldownMs(), cooldown.get(), measuredCooldown, learnedCooldown, background.get(), noInteract.get(), late.get()), StandardCharsets.UTF_8);
        } catch (IOException ignored) {}
    }

    /** The block a left click would hit along this look (your block reach), or null for air. */
    private net.minecraft.world.phys.BlockHitResult blockHit(float yaw, float pitch) {
        var eye = mc.player.getEyePosition();
        double p = Math.toRadians(pitch), yw = Math.toRadians(yaw);
        var dir = new net.minecraft.world.phys.Vec3(-Math.sin(yw) * Math.cos(p), -Math.sin(p), Math.cos(yw) * Math.cos(p));
        var hit = mc.level.clip(new net.minecraft.world.level.ClipContext(eye, eye.add(dir.scale(mc.player.blockInteractionRange())),
            net.minecraft.world.level.ClipContext.Block.OUTLINE, net.minecraft.world.level.ClipContext.Fluid.NONE, mc.player));
        return hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK ? hit : null;
    }

    /** The instrument you play with: in your hand, or (background) in the hotbar. */
    private ItemStack hornStack() {
        if (mc.player == null) return ItemStack.EMPTY;
        if (holding()) return mc.player.getMainHandItem();
        int i = hornSlot();
        return background.get() && i >= 0 ? mc.player.getInventory().getItem(i) : ItemStack.EMPTY;
    }

    private boolean onCooldown(ItemStack st) { return !st.isEmpty() && mc.player.getCooldowns().isOnCooldown(st); }
    private final java.util.ArrayDeque<Click> clicks = new java.util.ArrayDeque<>();
    private float ourAngle;
    private boolean ourClick;
    private long lastClick;

    private boolean playing;
    private String songName = "";
    private List<Note> song = List.of();
    private int index;
    private long startedAt, shift;

    public HornPlayer() {
        super(ReachThroughAddon.CATEGORY, "horn-player", "Plays songs on DiamondFire instruments like the Goat Horn: each note at its exact look angle. Notes, .txt or Note Block Studio .nbs files.", "instrument", "noteblock");
        title = "Goat Horn Player";
    }

    @Override
    public void onActivate() {
        load();
        playing = false;
        clicks.clear();
    }

    @Override
    public void onDeactivate() {
        playing = false;
        clicks.clear();
    }

    // ---- the panel in the module's settings ----

    private meteordevelopment.meteorclient.gui.widgets.containers.WVerticalList panel;
    private meteordevelopment.meteorclient.gui.GuiTheme panelTheme;

    @Override
    public meteordevelopment.meteorclient.gui.widgets.WWidget getWidget(meteordevelopment.meteorclient.gui.GuiTheme theme) {
        panelTheme = theme;
        panel = theme.verticalList();
        fillPanel();
        return panel;
    }

    private void refreshPanel() {
        if (panel == null) return;
        panel.clear();
        fillPanel();
    }

    private void fillPanel() {
        var theme = panelTheme;
        var top = panel.add(theme.horizontalList()).widget();
        var open = top.add(theme.button("Open songs folder")).widget();
        open.tooltip = "mining-master/songs/ in your game folder. Put Note Block Studio .nbs files (or .txt note lists) there.";
        open.action = HornPlayer::openSongsFolder;
        top.add(theme.button("Refresh")).widget().action = this::refreshPanel;
        if (playing) top.add(theme.button("Stop")).widget().action = () -> { togglePlay(); refreshPanel(); };
        var cd = top.add(theme.button(noCooldown.get() ? "Cooldown: off" : "Cooldown: on")).widget();
        cd.tooltip = "On: wait for the instrument's cooldown between notes. Off: send every note on time (the server still keeps notes that come too soon silent).";
        cd.action = () -> { noCooldown.set(!noCooldown.get()); refreshPanel(); };

        List<String> files = songFiles();
        if (files.isEmpty()) {
            panel.add(theme.label("No songs yet: open the songs folder and put .nbs files in it (download them yourself, e.g. made in Note Block Studio).", 480));
        }
        var table = panel.add(theme.table()).expandX().widget();
        for (String f : files) {
            String label = f;
            Nbs nbs = null;
            if (f.endsWith(".nbs")) {
                try {
                    nbs = parseNbs(Files.readAllBytes(SONGS.resolve(f)));
                    if (!nbs.title().isBlank()) label = nbs.title().strip() + "  (" + f + ")";
                } catch (IOException | RuntimeException ex) {
                    label = f + "  (can't read it)";
                }
            }
            table.add(theme.label(label)).expandCellX();
            if (nbs != null) {
                // which part this song follows: the horn plays one note at a time
                List<String> names = new ArrayList<>();
                List<Integer> ids = new ArrayList<>();
                names.add("Auto: " + partName(nbs, AUTO));
                ids.add(AUTO);
                for (int[] x : layers(nbs)) { names.add(layerLabel(nbs, x[0]) + " · " + instrumentName(x[2]) + " · " + x[1] + " notes"); ids.add(LAYER - x[0]); }
                List<int[]> insts = instruments(nbs);
                if (insts.size() > 1) for (int[] i : insts) { names.add("All " + instrumentName(i[0]) + " · " + i[1] + " notes"); ids.add(i[0]); }
                names.add("Everything");
                ids.add(ALL);
                int cur = Math.max(0, ids.indexOf(choice(f)));
                var dd = table.add(theme.dropdown(names.toArray(new String[0]), names.get(cur))).widget();
                dd.tooltip = "The part you play in this song (Auto = the melody). Everyone in a band can pick a different one.";
                dd.action = () -> setChoice(f, ids.get(names.indexOf(dd.get())));
            } else {
                table.add(theme.label(""));
            }
            var play = table.add(theme.button("Play")).widget();
            play.tooltip = band.get().isEmpty() ? "Play it now (the instrument in your hotbar)." : "Play it with your band (" + String.join(", ", band.get()) + ").";
            play.action = () -> { playFile(f); refreshPanel(); };
            table.row();
        }
        panel.add(theme.label(band.get().isEmpty()
            ? "Play together: add players with .horn band add <name> (they add you too). Everyone needs the same song file."
            : "Band: " + String.join(", ", band.get()) + "  (.horn band add / remove <name>)", 480));
    }

    /** Opens mining-master/songs/ in the system's file browser (creates it first). */
    public static void openSongsFolder() {
        try {
            ensureSongs();
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            String path = SONGS.toAbsolutePath().toString();
            String[] cmd = os.contains("win") ? new String[] {"explorer", path} : os.contains("mac") ? new String[] {"open", path} : new String[] {"xdg-open", path};
            new ProcessBuilder(cmd).start();
        } catch (IOException e) {
            meteordevelopment.meteorclient.utils.player.ChatUtils.warning("Couldn't open %s: %s", SONGS.toAbsolutePath(), String.valueOf(e.getMessage()));
        }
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

    /** The hotbar slot with an instrument for background play (-1 = none). */
    private int hornSlot() {
        if (mc.player == null) return -1;
        var inv = mc.player.getInventory();
        for (int i = 0; i < 9; i++) if (instrument(inv.getItem(i))) return i;
        return -1;
    }

    /** Can play now: holding it, or (background) it's in the hotbar. */
    private boolean available() { return holding() || background.get() && hornSlot() >= 0; }

    private String needInstrument() {
        return background.get() ? "Put an instrument (the Goat Horn) in your hotbar." : "Hold an instrument (the Goat Horn) in your main hand (or turn on find-in-hotbar).";
    }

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
        if (playing) { stop("Stopped."); sendBand("stop", ""); return; }
        start(null, 0, 1);
    }

    /** Play a song file from the panel or .horn play. */
    public void playFile(String file) {
        if (playing) { playing = false; sendBand("stop", ""); }
        songFile.set(file);
        if (!isActive()) toggle();
        start(null, 0, 1);
    }

    /**
     * Start the song. from = null: you started it (the band, if any, gets it too and everyone waits count-in-ms);
     * else the band player who started it, at that time and speed.
     */
    private void start(String from, long at, double bandSpeed) {
        if (!ServerInfo.onDiamondFire()) { Notices.warn(this, "Only on DiamondFire."); return; }
        if (from == null && !available()) { Notices.warn(this, "%s", needInstrument()); return; }
        if (!loadSong()) return;
        if (song.isEmpty()) { Notices.warn(this, "%s has no notes it can play.", songName); return; }
        if (from == null && band.get().isEmpty() && autoTranspose.get() && lowestAngle.get() < 44.5) fitToFloor();
        index = 0;
        shift = 0;
        clicks.clear();
        long now = System.currentTimeMillis();
        this.bandSpeed = from == null ? fitSpeed() : bandSpeed;
        if (from != null) {
            startedAt = at + clockOffset.get();
            Notices.info(this, "%s started %s: playing along in %.1f s%s", from, songName, Math.max(0, startedAt - now) / 1000.0,
                available() ? "." : " - " + needInstrument());
        } else if (!band.get().isEmpty() && !songFile.get().isBlank()) {
            startedAt = now + countIn.get();
            String file = fileName();
            sendBand("play", startedAt + " " + String.format(Locale.ROOT, "%.3f", speed()) + " " + crc(file) + " " + file);
            Notices.info(this, "Playing %s with %s in %.1f s.", songName, String.join(", ", band.get()), countIn.get() / 1000.0);
        } else {
            startedAt = now;
            Notices.info(this, "Playing %s (%d notes).", songName, song.size());
        }
        playing = true;
        pausedAt = 0;
        hlogStart();
    }

    /** The speed this song plays at: the band leader's, or slowed to fit the cooldown; null = the speed setting. */
    private Double bandSpeed;

    /** auto-transpose: move the whole song up so its lowest note is at or above lowest-angle (whole half steps, so it stays in tune). */
    private void fitToFloor() {
        double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
        for (Note n : song) { lo = Math.min(lo, n.note()); hi = Math.max(hi, n.note()); }
        double free = lowestFreeNote();
        if (lo >= free - 0.001) return;
        int up = (int) Math.ceil(free - lo - 0.001);
        if (hi + up > 24.001) {
            Notices.info(this, "Notes below %s don't play (lowest-angle) and the song is too wide to move up: those play an octave higher.", noteName(Math.ceil(free)));
            return;
        }
        List<Note> moved = new ArrayList<>(song.size());
        for (Note n : song) moved.add(new Note(n.at(), n.note() + up));
        song = moved;
        Notices.info(this, "Moved the song up %d half step%s: notes below %s don't play (lowest-angle).", up, up == 1 ? "" : "s", noteName(Math.ceil(free)));
    }

    /** slow-to-fit: the speed at which the closest two notes are still a cooldown apart (null = no need). */
    private Double fitSpeed() {
        if (!slowToFit.get() || noCooldown.get() || song.size() < 2) return null;
        long gap = Long.MAX_VALUE;
        for (int i = 1; i < song.size(); i++) gap = Math.min(gap, song.get(i).at() - song.get(i - 1).at());
        double need = cooldownMs(); // safety-margin-ms included
        double fit = gap / need;
        if (gap <= 0 || fit >= speed.get()) return null;
        Notices.info(this, "Slowed to %.0f%% so every note fits the cooldown (closest notes %d ms apart).", fit * 100, gap);
        return Math.max(0.1, fit);
    }

    private double speed() { return bandSpeed != null ? bandSpeed : speed.get(); }

    private void stop(String why) {
        playing = false;
        if (restoreTicks > 0) { restoreTicks = 0; restoreLook(); }
        Notices.info(this, "%s", why);
    }

    // ---- playing together ----

    /** Marks a band message (sent by /msg, hidden from chat on both sides). */
    private static final String MARK = "\u266Bmm-band";
    private static final Pattern NAME_OK = Pattern.compile("[A-Za-z0-9_]{3,16}");
    private long lastBandMsg;

    private String fileName() {
        Path p = findSong(songFile.get().trim());
        return p == null ? songFile.get().trim() : p.getFileName().toString();
    }

    /** A short checksum of a song file, so the band can tell when their copies differ. */
    private static String crc(String file) {
        try {
            Path p = findSong(file);
            if (p == null) return "0";
            java.util.zip.CRC32 c = new java.util.zip.CRC32();
            c.update(Files.readAllBytes(p));
            return Long.toHexString(c.getValue());
        } catch (IOException e) {
            return "0";
        }
    }

    /** One private message to each band player. */
    private void sendBand(String what, String args) {
        if (mc.player == null || mc.getConnection() == null || band.get().isEmpty()) return;
        for (String n : band.get()) {
            if (!NAME_OK.matcher(n).matches() || n.equalsIgnoreCase(mc.player.getName().getString())) continue;
            mc.getConnection().sendCommand("msg " + n + " " + MARK + " " + mc.player.getName().getString() + " " + what + (args.isEmpty() ? "" : " " + args));
        }
    }

    @EventHandler
    private void onChat(meteordevelopment.meteorclient.events.game.ReceiveMessageEvent e) {
        String text = e.getMessage().getString();
        int m = text.indexOf(MARK);
        if (m < 0) return;
        e.cancel(); // never shown: not for reading
        if (mc.player == null || !acceptBand.get()) return;
        String me = mc.player.getName().getString();
        String[] w = text.substring(m + MARK.length()).trim().split(" ", 6);
        if (w.length < 2) return;
        String from = w[0];
        // only from your band, and the server's own part of the message (before the mark) has to name them as sender
        String bandName = null;
        for (String n : band.get()) if (n.equalsIgnoreCase(from)) bandName = n;
        if (bandName == null || from.equalsIgnoreCase(me)) return;
        if (!sentBy(text.substring(0, m), bandName)) return; // your own copy, or not a real private message from them
        long now = System.currentTimeMillis();
        if (now - lastBandMsg < 1000) return; // one start or stop a second at most
        lastBandMsg = now;
        if (w[1].equals("stop")) {
            if (playing) stop(bandName + " stopped the song.");
            return;
        }
        if (!w[1].equals("play") || w.length < 6) return;
        long at;
        double sp;
        try {
            at = Long.parseLong(w[2]);
            sp = Double.parseDouble(w[3]);
        } catch (NumberFormatException ex) {
            return;
        }
        String file = w[5].trim();
        if (file.contains("/") || file.contains("\\") || file.contains("..") || !(file.endsWith(".nbs") || file.endsWith(".txt"))) return;
        if (at < now - 10_000 || at > now + 60_000 || sp < 0.1 || sp > 4) return;
        if (findSong(file) == null) {
            Notices.warn(this, "%s wants to play %s with you: you don't have it. Put the same file in mining-master/songs/.", bandName, file);
            return;
        }
        if (!crc(file).equals(w[4])) Notices.warn(this, "Your %s isn't the same file as %s's: it may not line up.", file, bandName);
        if (!isActive()) return;
        playing = false;
        songFile.set(file);
        start(bandName, at, sp);
    }

    /** DiamondFire's private message: "» [Name → You] text" (your own copy is "» [You → Name] text"). */
    private static final Pattern DM = Pattern.compile("^\\s*»?\\s*\\[([A-Za-z0-9_]{3,16}) → You\\]\\s*$");

    /** Everything before the mark is exactly DiamondFire's "» [them → You] ": nobody can type that in a message. */
    private static boolean sentBy(String head, String from) {
        Matcher mm = DM.matcher(head);
        return mm.matches() && mm.group(1).equalsIgnoreCase(from);
    }

    public List<String> bandList() { return band.get(); }

    public boolean bandAdd(String name) {
        if (!NAME_OK.matcher(name).matches()) return false;
        List<String> l = new ArrayList<>(band.get());
        if (l.stream().noneMatch(n -> n.equalsIgnoreCase(name))) l.add(name);
        band.set(l);
        return true;
    }

    public void bandRemove(String name) {
        List<String> l = new ArrayList<>(band.get());
        l.removeIf(n -> n.equalsIgnoreCase(name));
        band.set(l);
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
            if (p.toString().toLowerCase(Locale.ROOT).endsWith(".nbs")) {
                Nbs n = parseNbs(Files.readAllBytes(p));
                int c = choice(songName);
                if (!n.title().isBlank()) songName = n.title().strip();
                song = fromNbs(n, c);
                songName += " · " + partName(n, c);
            } else {
                song = fromText(Files.readString(p, StandardCharsets.UTF_8));
            }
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

    private static final String[] BUNDLED = {"ode-to-joy.nbs", "ode-to-joy.txt"};

    /** Makes mining-master/songs/; the first time, with the songs that come with the mod in it. */
    private static void ensureSongs() throws IOException {
        if (Files.isDirectory(SONGS)) return;
        Files.createDirectories(SONGS);
        for (String f : BUNDLED) {
            try (var in = HornPlayer.class.getResourceAsStream("/mining-master-songs/" + f)) {
                if (in != null) Files.copy(in, SONGS.resolve(f));
            }
        }
    }

    /** The files in mining-master/songs/ (creates the folder). */
    public static List<String> songFiles() {
        try {
            ensureSongs();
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
        double t = 0, step = stepMs.get();
        for (String line : text.split("\\R")) {
            // a # right after a note letter is a sharp, any other # starts a comment
            int hash = line.indexOf('#');
            while (hash > 0 && Character.isLetter(line.charAt(hash - 1))) hash = line.indexOf('#', hash + 1);
            if (hash >= 0) line = line.substring(0, hash);
            String[] words = line.trim().split("\\s+");
            // "@step 400": the time per beat from here on (ms)
            if (words.length >= 2 && words[0].equalsIgnoreCase("@step")) { step = Double.parseDouble(words[1]); continue; }
            for (String s : words) {
                if (s.isEmpty() || s.equals("|")) continue; // | = bar line, only for reading
                // "E4*2" = two beats, "E4*0.5" = half a beat
                double beats = 1;
                int star = s.indexOf('*');
                if (star > 0) { beats = Double.parseDouble(s.substring(star + 1)); s = s.substring(0, star); }
                if (!s.equals("-")) {
                    Double n = parseNote(s);
                    if (n == null) throw new IllegalArgumentException("not a note: " + s);
                    double f = fit(n);
                    if (!Double.isNaN(f)) out.add(new Note(Math.round(t), f));
                }
                t += step * beats;
            }
        }
        return out;
    }

    // ---- .nbs: one instrument of the song ----

    /** One note of a .nbs file: its tick, instrument and note (0-24 before transpose, fractions = fine tuning). */
    private record Raw(int tick, int layer, int inst, double key) {}
    /** A parsed .nbs file. */
    private record Nbs(String title, double ticksPerSecond, List<Raw> notes, List<String> layerNames) {}

    private static final String[] INSTRUMENTS = {"Harp", "Double Bass", "Bass Drum", "Snare Drum", "Click", "Guitar", "Flute", "Bell",
        "Chime", "Xylophone", "Iron Xylophone", "Cow Bell", "Didgeridoo", "Bit", "Banjo", "Pling"};

    private static String instrumentName(int i) { return i >= 0 && i < INSTRUMENTS.length ? INSTRUMENTS[i] : "Custom " + i; }

    private static boolean drum(int i) { return i == 2 || i == 3 || i == 4; }

    /** Note Block Studio .nbs, the old format and the new one (version 1-5). */
    private static Nbs parseNbs(byte[] bytes) {
        ByteBuffer b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        int first = b.getShort() & 0xFFFF;
        int version = 0;
        if (first == 0) {
            version = b.get();
            b.get(); // vanilla instrument count
            if (version >= 3) b.getShort(); // length
        }
        int layerCount = b.getShort();
        String title = readString(b);
        for (int i = 0; i < 3; i++) readString(b); // author, original author, description
        double tps = (b.getShort() & 0xFFFF) / 100.0;
        if (tps <= 0) tps = 10;
        b.get(); b.get(); b.get(); // auto-save, its minutes, time signature
        b.getInt(); b.getInt(); b.getInt(); b.getInt(); b.getInt(); // minutes, clicks, blocks added, removed
        readString(b); // midi file name
        if (version >= 4) { b.get(); b.get(); b.getShort(); } // loop, loop count, loop start
        List<Raw> out = new ArrayList<>();
        int tick = -1;
        while (b.remaining() >= 2) {
            int jump = b.getShort() & 0xFFFF;
            if (jump == 0) break;
            tick += jump;
            int layer = -1;
            while (b.remaining() >= 2) {
                int lj = b.getShort() & 0xFFFF;
                if (lj == 0) break;
                layer += lj;
                int inst = b.get() & 0xFF;
                int key = b.get() & 0xFF;
                int cents = 0;
                if (version >= 4) { b.get(); b.get(); cents = b.getShort(); }
                out.add(new Raw(tick, layer, inst, key - 33 + cents / 100.0)); // key 33 = F#3
            }
        }
        // the layer names come after the notes (best effort: a song plays without them)
        List<String> names = new ArrayList<>();
        try {
            for (int i = 0; i < layerCount; i++) {
                names.add(readString(b).strip());
                if (version >= 4) b.get(); // locked
                b.get(); // volume
                if (version >= 2) b.get(); // stereo
            }
        } catch (RuntimeException ignored) {}
        return new Nbs(title, tps, out, names);
    }

    private static String readString(ByteBuffer b) {
        int len = b.getInt();
        if (len < 0 || len > b.remaining()) throw new IllegalArgumentException("not a .nbs file");
        byte[] s = new byte[len];
        b.get(s);
        return new String(s, StandardCharsets.UTF_8);
    }

    /** The instruments in a song and how many notes each has, most first. */
    private static List<int[]> instruments(Nbs n) {
        java.util.Map<Integer, Integer> c = new java.util.TreeMap<>();
        for (Raw r : n.notes()) c.merge(r.inst(), 1, Integer::sum);
        List<int[]> out = new ArrayList<>();
        for (var e : c.entrySet()) out.add(new int[] {e.getKey(), e.getValue()});
        out.sort((x, y) -> Integer.compare(y[1], x[1]));
        return out;
    }

    /** Auto: the instrument with the most notes that isn't a drum (a drum if that's all there is). */
    private static int autoInstrument(Nbs n) {
        List<int[]> l = instruments(n);
        for (int[] i : l) if (!drum(i[0])) return i[0];
        return l.isEmpty() ? 0 : l.get(0)[0];
    }

    public static final int AUTO = -1, ALL = -2, LAYER = -1000;

    private static boolean isLayer(int code) { return code <= LAYER; }

    private static int layerOf(int code) { return LAYER - code; }

    private static boolean inPart(Raw r, int code) {
        return code == ALL || (isLayer(code) ? r.layer() == layerOf(code) : r.inst() == code);
    }

    /** Layers with notes: {layer, notes, main instrument, average key × 100}. */
    private static List<int[]> layers(Nbs n) {
        java.util.Map<Integer, List<Raw>> by = new java.util.TreeMap<>();
        for (Raw r : n.notes()) by.computeIfAbsent(r.layer(), k -> new ArrayList<>()).add(r);
        List<int[]> out = new ArrayList<>();
        for (var e : by.entrySet()) {
            java.util.Map<Integer, Integer> inst = new java.util.HashMap<>();
            double sum = 0;
            for (Raw r : e.getValue()) { inst.merge(r.inst(), 1, Integer::sum); sum += r.key(); }
            int main = inst.entrySet().stream().max(java.util.Map.Entry.comparingByValue()).get().getKey();
            out.add(new int[] {e.getKey(), e.getValue().size(), main, (int) Math.round(sum / e.getValue().size() * 100)});
        }
        return out;
    }

    /**
     * Auto: the melody. Of the layers with at least a third as many notes as the busiest one (drums left out), the one
     * that sits highest. Human-made songs often put melody and accompaniment on the same instrument, on their own layers.
     */
    private static int autoPart(Nbs n) {
        List<int[]> l = layers(n);
        if (l.isEmpty()) return ALL;
        int most = 0;
        for (int[] x : l) if (!drum(x[2])) most = Math.max(most, x[1]);
        int[] best = null;
        for (int[] x : l) {
            if (drum(x[2]) && most > 0) continue;
            if (x[1] * 3 < most) continue;
            if (best == null || x[3] > best[3]) best = x;
        }
        return best == null ? ALL : LAYER - best[0];
    }

    private static String layerLabel(Nbs n, int layer) {
        String name = layer < n.layerNames().size() ? n.layerNames().get(layer) : "";
        return "Layer " + (layer + 1) + (name.isEmpty() ? "" : " \"" + name + "\"");
    }

    private static String partName(Nbs n, int code) {
        if (code == AUTO) code = autoPart(n);
        if (code == ALL) return "everything";
        if (isLayer(code)) {
            for (int[] x : layers(n)) if (x[0] == layerOf(code)) return layerLabel(n, x[0]) + " (" + instrumentName(x[2]) + ")";
            return layerLabel(n, layerOf(code));
        }
        return "all " + instrumentName(code);
    }

    /** The song's notes for one part (a layer, an instrument, or ALL): one note at a time, chords by the chords setting. */
    private List<Note> fromNbs(Nbs n, int part) {
        if (part == AUTO) part = autoPart(n);
        List<Note> out = new ArrayList<>();
        int tick = Integer.MIN_VALUE;
        double pick = Double.NaN;
        for (Raw r : n.notes()) {
            if (!inPart(r, part)) continue;
            if (r.tick() != tick) {
                if (!Double.isNaN(pick)) out.add(new Note(Math.round(tick * 1000 / n.ticksPerSecond()), pick));
                tick = r.tick();
                pick = Double.NaN;
            }
            double k = fit(r.key());
            if (Double.isNaN(k)) continue;
            if (Double.isNaN(pick)) pick = k;
            else if (chord.get() == Chord.Highest) pick = Math.max(pick, k);
            else if (chord.get() == Chord.Lowest) pick = Math.min(pick, k);
        }
        if (!Double.isNaN(pick)) out.add(new Note(Math.round(tick * 1000 / n.ticksPerSecond()), pick));
        if (fillGaps.get() && band.get().isEmpty() && part != ALL && out.size() >= 2) out = fill(n, part, out); // in a band the others play those parts
        return out;
    }

    /**
     * fill-gaps: where the part rests, the highest note the other layers play there - only where it fits between its
     * neighbours as well as the part's own closest notes do, so the song needn't slow down any further for it.
     */
    private List<Note> fill(Nbs n, int part, List<Note> main) {
        long minGap = Long.MAX_VALUE;
        for (int i = 1; i < main.size(); i++) minGap = Math.min(minGap, main.get(i).at() - main.get(i - 1).at());
        java.util.TreeMap<Long, Double> others = new java.util.TreeMap<>();
        for (Raw r : n.notes()) {
            if (inPart(r, part) || drum(r.inst())) continue;
            double k = fit(r.key());
            if (Double.isNaN(k)) continue;
            others.merge(Math.round(r.tick() * 1000 / n.ticksPerSecond()), k, Math::max);
        }
        java.util.TreeMap<Long, Double> all = new java.util.TreeMap<>();
        for (Note x : main) all.put(x.at(), x.note());
        int added = 0;
        for (var e : others.entrySet()) {
            long t = e.getKey();
            if (all.containsKey(t)) continue;
            Long before = all.lowerKey(t), after = all.higherKey(t);
            if (before != null && t - before < minGap || after != null && after - t < minGap) continue;
            all.put(t, e.getValue());
            added++;
        }
        if (added == 0) return main;
        List<Note> out = new ArrayList<>(all.size());
        for (var e : all.entrySet()) out.add(new Note(e.getKey(), e.getValue()));
        return out;
    }

    // ---- which instrument each song follows (mining-master/songs/instruments.txt) ----

    private static final Path CHOICES = SONGS.resolve("instruments.txt");
    private final java.util.Map<String, Integer> choices = new java.util.HashMap<>();
    private boolean choicesLoaded;

    private int choice(String file) {
        loadChoices();
        return choices.getOrDefault(file, AUTO);
    }

    private void setChoice(String file, int inst) {
        loadChoices();
        if (inst == AUTO) choices.remove(file);
        else choices.put(file, inst);
        StringBuilder sb = new StringBuilder("# song file = part it follows: layer <n>, an instrument number, or all; not listed = auto (the melody)\n");
        for (var e : new java.util.TreeMap<>(choices).entrySet()) sb.append(e.getKey()).append(" = ").append(e.getValue() == ALL ? "all" : isLayer(e.getValue()) ? "layer " + (layerOf(e.getValue()) + 1) : String.valueOf(e.getValue())).append('\n');
        try {
            Files.createDirectories(SONGS);
            Files.writeString(CHOICES, sb.toString(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            Notices.warn(this, "Couldn't save %s: %s", CHOICES.getFileName(), String.valueOf(ex.getMessage()));
        }
    }

    private void loadChoices() {
        if (choicesLoaded) return;
        choicesLoaded = true;
        try {
            if (!Files.exists(CHOICES)) return;
            for (String line : Files.readAllLines(CHOICES, StandardCharsets.UTF_8)) {
                int eq = line.lastIndexOf('=');
                if (line.startsWith("#") || eq < 0) continue;
                String v = line.substring(eq + 1).trim();
                try {
                    int code = v.equalsIgnoreCase("all") ? ALL
                        : v.toLowerCase(Locale.ROOT).startsWith("layer") ? LAYER - (Integer.parseInt(v.substring(5).trim()) - 1)
                        : Integer.parseInt(v);
                    choices.put(line.substring(0, eq).trim(), code);
                } catch (NumberFormatException ignored) {}
            }
        } catch (IOException ignored) {}
    }

    // ---- playing ----

    @EventHandler
    private void onTick(TickEvent.Post e) { playStep(); }

    /** Every frame too, so notes land on time instead of on the next 50 ms tick. */
    @EventHandler
    private void onFrame(meteordevelopment.meteorclient.events.render.Render2DEvent e) { playStep(); }

    /** pause-in-menus: when the song was paused (0 = not paused). */
    private long pausedAt;

    private boolean menuOpen() { return mc.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>; }

    private void playStep() {
        if (!playing || mc.player == null || mc.getConnection() == null) return;
        if (!ServerInfo.onDiamondFire()) { stop("Stopped: left DiamondFire."); return; }
        long now = System.currentTimeMillis();
        if (now < startedAt) return; // the count-in, or the pause before a loop starts again
        if (!available()) { stop(background.get() ? "Stopped: no instrument in your hotbar." : "Stopped: no instrument in your main hand."); return; }
        if (pauseInMenus.get() && !holding() && menuOpen()) {
            if (pausedAt == 0) { pausedAt = now; hlog("  PAUSE: menu open"); }
            return;
        }
        if (pausedAt != 0) { startedAt += now - pausedAt; hlog("  RESUME after %d ms", now - pausedAt); pausedAt = 0; }
        long songTime = (long) ((now - startedAt) * speed()) - shift;
        if (index >= song.size()) {
            if (loop.get()) {
                index = 0;
                shift = 0;
                startedAt = now + Math.max(cooldownMs(), stepMs.get());
                return;
            }
            stop("Song done.");
            return;
        }
        if (songTime < song.get(index).at()) return;
        if (now - lastClick < cooldownMs() || !noCooldown.get() && onCooldown(hornStack())) return; // the overlay on the instrument: not ready yet
        // Skip: of the notes already due, play the newest. Wait: play the next one and let the rest wait as long.
        if (late.get() == Late.Skip) while (index + 1 < song.size() && song.get(index + 1).at() <= songTime) index++;
        Note n = song.get(index++);
        if (late.get() == Late.Wait) shift += songTime - n.at();
        float a = angleFor(pitchOf(n.note()));
        hlog("NOTE %d/%d %s (%.2f) due %d late %d ms -> angle %.2f", index, song.size(), noteName(n.note()), n.note(), n.at(), songTime - n.at(), a);
        if (!Float.isNaN(a)) click(a, n.note());
        else hlog("  SKIP: no angle plays that pitch");
        if (showPlaying.get()) Notices.overlay(this, String.format(Locale.ROOT, "♪ %s  %s  %d/%d", songName, noteName(n.note()), index, song.size()));
    }

    /** Look at this pitch angle (server side, or the camera too) and left click the air. */
    private void click(float angle) { click(angle, Double.NaN); }

    /** note: the note being played (NaN = not from a song), for the octave-up fallback. */
    private void click(float angle, double note) {
        lastClick = System.currentTimeMillis();
        float yaw = mc.player.getYRot();
        // below lowest-angle notes don't play: the same note an octave up
        // (lowest-angle 45 = no limit: the bottom note sits a hair past 45° on the learned line and plays fine)
        if (lowestAngle.get() < 44.5 && angle > lowestAngle.get() + 0.25 && !Double.isNaN(note) && note + 12 <= 24.001) {
            float up = angleFor(pitchOf(note + 12));
            if (!Float.isNaN(up)) {
                hlog("  octave up: %s is below lowest-angle, playing %s", noteName(note), noteName(note + 12));
                angle = up;
            }
        }
        if (noInteract.get()) {
            Float free = airYaw(yaw, angle);
            if (free == null) {
                Notices.warn(this, "Someone is in reach all around you: note left out.");
                hlog("  SKIP: someone in reach all around");
                return;
            }
            if (free != yaw) hlog("  turned %.0f° for someone in reach", free - yaw);
            yaw = free;
        }
        if (moveCamera.get()) {
            mc.player.setYRot(yaw);
            mc.player.setXRot(angle);
        }
        punch(yaw, angle);
    }

    /** The lowest note (0-24) at or above lowest-angle. */
    private double lowestFreeNote() {
        double p = intercept - lowestAngle.get() * slope;
        return p <= 0.5 ? 0 : Math.max(0, 12 + 12 * Math.log(p) / Math.log(2));
    }

    /** The yaw nearest to this one where looking at this pitch hits nobody in reach, or null if every way does. */
    private Float airYaw(float yaw, float pitch) {
        if (air(yaw, pitch)) return yaw;
        for (int d = 10; d <= 180; d += 10) {
            if (air(yaw + d, pitch)) return yaw + d;
            if (air(yaw - d, pitch)) return yaw - d;
        }
        return null;
    }

    /** Nobody (player, mob or other entity you could hit) along this look within reach. Blocks don't matter. */
    private boolean air(float yaw, float pitch) {
        var eye = mc.player.getEyePosition();
        double p = Math.toRadians(pitch), yw = Math.toRadians(yaw);
        var dir = new net.minecraft.world.phys.Vec3(-Math.sin(yw) * Math.cos(p), -Math.sin(p), Math.cos(yw) * Math.cos(p));
        double reach = mc.player.entityInteractionRange() + 0.5;
        var end = eye.add(dir.scale(reach));
        var box = mc.player.getBoundingBox().expandTowards(dir.scale(reach)).inflate(1);
        for (var en : mc.level.getEntities(mc.player, box, x -> !x.isSpectator() && x.isPickable())) {
            if (en.getBoundingBox().inflate(en.getPickRadius() + 0.3).clip(eye, end).isPresent()) return false;
        }
        return true;
    }

    /**
     * Tell the server where you look, punch, and tell it your real look again: three packets in a row, so the punch
     * is always at this angle (the server reads them in order) and nothing else waits on a tick.
     */
    private void punch(float yaw, float angle) {
        if (mc.player == null || mc.getConnection() == null) return;
        var con = mc.getConnection();
        boolean ground = mc.player.onGround(), wall = mc.player.horizontalCollision;
        int prev = -1, slot = -1;
        if (!holding()) {
            // find-in-hotbar: the instrument in hand for just this punch, then straight back to your item
            if (!background.get() || menuOpen()) { hlog("  SKIP: menu open / not holding it"); return; }
            slot = hornSlot();
            if (slot < 0) { hlog("  SKIP: no instrument in the hotbar"); return; }
            prev = mc.player.getInventory().getSelectedSlot();
        }
        ourClick = true;
        ourAngle = angle;
        // a block in reach where the note points: a real left click hits that block, so send that (an air punch is
        // ignored by the server then); straight away cancelled, like a tap
        net.minecraft.world.phys.BlockHitResult block = blockHit(yaw, angle);
        if (block != null && mc.level.getBlockState(block.getBlockPos()).getDestroySpeed(mc.level, block.getBlockPos()) == 0) {
            hlog("  block in reach breaks at a touch (%s): air punch instead", mc.level.getBlockState(block.getBlockPos()).getBlock().getName().getString());
            block = null;
        }
        hlog("  SENT yaw %.1f pitch %.2f %s, %s, on cooldown: %s", yaw, angle, slot >= 0 ? "from hotbar slot " + (slot + 1) : "held",
            block != null ? "hit block " + block.getBlockPos().toShortString() : "air punch", onCooldown(hornStack()));
        con.send(new net.minecraft.network.protocol.game.ServerboundMovePlayerPacket.Rot(yaw, angle, ground, wall));
        if (slot >= 0) {
            mc.player.getInventory().setSelectedSlot(slot);
            con.send(new net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket(slot));
        } else {
            mc.player.swing(InteractionHand.MAIN_HAND, mc.player.getMainHandItem().getAttackAnimation(), false);
        }
        if (block != null) {
            con.send(new net.minecraft.network.protocol.game.ServerboundPlayerActionPacket(
                net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, block.getBlockPos(), block.getDirection()));
            con.send(new net.minecraft.network.protocol.game.ServerboundPlayerActionPacket(
                net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK, block.getBlockPos(), block.getDirection()));
        } else {
            con.send(ServerboundPunchPacket.INSTANCE);
        }
        if (slot >= 0) {
            mc.player.getInventory().setSelectedSlot(prev);
            con.send(new net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket(prev));
        }
        // your real look goes back 2 ticks later: DiamondFire reads the angle a moment after the punch, not at it
        int back = calibLookBack >= 0 ? calibLookBack : lookBack.get();
        if (moveCamera.get()) restoreTicks = 0;
        else if (back == 0) { restoreTicks = 0; restoreLook(); }
        else restoreTicks = back;
        ourClick = false;
    }

    // ---- learning ----

    @EventHandler
    private void onSend(PacketEvent.Send e) {
        boolean hitBlock = e.packet instanceof net.minecraft.network.protocol.game.ServerboundPlayerActionPacket pa
            && pa.getAction() == net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK;
        if (!(e.packet instanceof ServerboundPunchPacket || hitBlock) || !(holding() || ourClick)) return;
        long now = System.currentTimeMillis();
        clicks.addLast(new Click(ourClick ? ourAngle : mc.player.getXRot(), now, lastPunch == 0 ? Long.MAX_VALUE : now - lastPunch, ourClick));
        lastPunch = now;
        while (clicks.size() > 16) clicks.removeFirst();
    }

    private long lastPunch;

    /** Clicks that never got a sound: if one of ours came quickly after the last, the cooldown is longer than we wait. */
    private void missed(Click c) {
        if (c.ours() && playing) hlog("  SILENT: the note at %.2f° (sent %d ms after the one before) got no sound", c.angle(), c.gap() == Long.MAX_VALUE ? -1 : c.gap());
        if (!c.ours() || !playing || !autoCooldown.get() || noCooldown.get() || c.gap() == Long.MAX_VALUE) return;
        if (c.gap() >= cooldownMs() + 150) return; // not about speed (someone in the way, lag...)
        long need = Math.min(2000, c.gap() + 50);
        if (need <= learnedCooldown) return;
        learnedCooldown = need;
        Notices.info(this, "A note %d ms after the last one went silent: waiting %d ms between notes now.", c.gap(), cooldownMs());
    }

    private void expireClicks(long now) {
        while (!clicks.isEmpty() && now - clicks.peekFirst().at() > 1200) missed(clicks.removeFirst());
    }

    /** Ticks until your real look is sent again after a note (0 = nothing to send). */
    private int restoreTicks;

    private void restoreLook() {
        if (mc.player == null || mc.getConnection() == null) return;
        mc.getConnection().send(new net.minecraft.network.protocol.game.ServerboundMovePlayerPacket.Rot(mc.player.getYRot(), mc.player.getXRot(),
            mc.player.onGround(), mc.player.horizontalCollision));
    }

    // ---- calibration (the Horn Calibrator dev module) ----

    /** One test click: when (ms from the start), the angle, what it tests; at = when it was really sent (0 = not yet). */
    private static final class Step {
        final long when; final float angle; final String what; final int gap;
        int lookBack = -1; // the look-back test: ticks before the real look goes back (-1 = the setting)
        long at;
        Step(long when, float angle, String what, int gap) { this.when = when; this.angle = angle; this.what = what; this.gap = gap; }
    }

    /** What the Horn Calibrator tests and whether it sets what it finds. */
    public record CalibOptions(boolean cooldown, int repeats, int fineStep, boolean down, boolean everyNote, boolean lookBack, boolean margin, boolean apply) {
        public static CalibOptions defaults() { return new CalibOptions(true, 3, 5, true, false, true, true, true); }
    }

    private List<Step> calib;
    private CalibOptions calibOpt;
    private long calibStart;
    private Runnable calibDone;
    /** The look-back the step being sent uses (-1 = the look-back-ticks setting). */
    private int calibLookBack = -1;
    private final java.util.Set<Long> calibHeard = new java.util.HashSet<>();
    private final List<Long> calibDelays = new ArrayList<>();
    private final java.util.Map<Long, Double> calibCents = new java.util.HashMap<>(), calibPitch = new java.util.HashMap<>();
    /** Rough check first, then the fine gaps around where the Goat Horn's cooldown is. */
    private static final int[] COARSE = {600, 400, 325};
    private static final int FINE_TOP = 270, FINE_BOTTOM = 210;
    /** Rest after each pair: longer than any cooldown, so the first note of the next pair always plays. */
    private static final int REST = 700;
    private static final Path CALIB = DIR.resolve("horn-calibration.txt");

    public boolean calibrating() { return calib != null; }

    /** Start the test (the instrument in your hotbar or hand, on flat ground, clear air ahead). */
    public boolean startCalibration(Runnable done) { return startCalibration(done, CalibOptions.defaults()); }

    public boolean startCalibration(Runnable done, CalibOptions o) {
        if (mc.player == null || !available()) { Notices.warn(this, "%s", needInstrument()); return false; }
        if (playing) stop("Stopped for the calibration.");
        load();
        calib = new ArrayList<>();
        calibOpt = o;
        calibHeard.clear();
        calibDelays.clear();
        calibCents.clear();
        calibPitch.clear();
        calibDone = done;
        long t = 500;
        // 1: cooldown - two notes this far apart, then a rest; level (F#4) then a little up so they differ.
        // The fine gaps are tried several times, in separate rounds, so one lag spike doesn't decide it.
        if (o.cooldown()) {
            for (int g : COARSE) { calib.add(new Step(t, 0f, "first", g)); calib.add(new Step(t + g, -10f, "second", g)); t += g + REST; }
            for (int r = 0; r < Math.max(1, o.repeats()); r++) {
                for (int g = FINE_TOP; g >= FINE_BOTTOM; g -= Math.max(1, o.fineStep())) {
                    calib.add(new Step(t, 0f, "first", g));
                    calib.add(new Step(t + g, -10f, "second", g));
                    t += g + REST;
                }
            }
        }
        // 2: looking further down each time, without turning
        if (o.down()) for (int a = 10; a <= 44; a += 2) { calib.add(new Step(t, a, "down", 0)); t += REST + 100; }
        // 3: look-back - quick notes far apart in pitch, your real look sent back after 0, 1, 2, 3 ticks: too soon and
        // the server reads your own look instead, so the note comes out at the wrong pitch
        if (o.lookBack()) for (int b = 0; b <= 3; b++) {
            for (int i = 0; i < 6; i++) {
                Step st = new Step(t, i % 2 == 0 ? -25f : 20f, "back" + b, 0);
                st.lookBack = b;
                calib.add(st);
                t += 330;
            }
            t += REST;
        }
        // 4 (optional): every note, F#3 to F#5
        if (o.everyNote()) for (int n = 0; n <= 24; n++) {
            float a = angleFor(pitchOf(n));
            if (Float.isNaN(a)) continue;
            calib.add(new Step(t, a, "note" + n, 0));
            t += REST;
        }
        if (calib.isEmpty()) { calib = null; Notices.warn(this, "Nothing to calibrate: every test is off."); return false; }
        calibStart = System.currentTimeMillis();
        Notices.info(this, "Calibrating: about %d s. Stand still on flat ground, don't move the mouse.", (t + 1500) / 1000);
        return true;
    }

    public void stopCalibration() {
        if (calib == null) return;
        calib = null;
        calibLookBack = -1;
        if (restoreTicks > 0) { restoreTicks = 0; restoreLook(); }
        Notices.info(this, "Calibration stopped.");
    }

    /** How far through the calibration is (0-1), for the module's info. */
    public double calibProgress() {
        if (calib == null) return 0;
        long sent = calib.stream().filter(s -> s.at != 0).count();
        return (double) sent / calib.size();
    }

    private void calibStep(long now) {
        long t = now - calibStart;
        for (Step st : calib) {
            if (st.at != 0 || t < st.when) continue;
            float yaw = mc.player.getYRot();
            calibLookBack = st.lookBack;
            if (st.what.equals("down")) {
                punch(yaw, st.angle); // straight, no turning: that's the test
            } else {
                Float free = airYaw(yaw, st.angle);
                punch(free == null ? yaw : free, st.angle);
            }
            calibLookBack = -1;
            st.at = lastPunch;
            return; // one a frame
        }
        Step last = calib.get(calib.size() - 1);
        if (last.at != 0 && now - last.at > 1500) finishCalibration();
    }

    private boolean heard(Step st) { return st != null && st.at != 0 && calibHeard.contains(st.at); }

    private boolean inTune(Step st) {
        Double c = heard(st) ? calibCents.get(st.at) : null;
        return c != null && Math.abs(c) <= 30;
    }

    private void finishCalibration() {
        List<Step> steps = calib;
        CalibOptions o = calibOpt;
        calib = null;
        calibLookBack = -1;
        if (restoreTicks > 0) { restoreTicks = 0; restoreLook(); }
        StringBuilder rep = new StringBuilder("# Horn calibration " + java.time.LocalDateTime.now().withNano(0) + "\n");
        List<String> summary = new ArrayList<>();
        if (!o.apply()) rep.append("(apply off: nothing was changed, these are only the results)\n");

        // cooldown: per gap, of the pairs whose first note played, how many second notes played too
        if (o.cooldown()) {
            java.util.TreeMap<Integer, int[]> byGap = new java.util.TreeMap<>(java.util.Comparator.reverseOrder()); // gap -> {played, tries, lost first}
            Step first = null;
            for (Step st : steps) {
                if (st.what.equals("first")) first = st;
                else if (st.what.equals("second") && first != null) {
                    int[] c = byGap.computeIfAbsent(st.gap, k -> new int[3]);
                    if (!heard(first)) c[2]++; // the first note was lost (lag?): this pair says nothing
                    else { c[1]++; if (heard(st)) c[0]++; }
                    first = null;
                }
            }
            int cd = -1, lastSilent = -1;
            boolean broken = false;
            rep.append("\nCooldown test (second note played / tries):\n");
            for (var en : byGap.entrySet()) {
                int[] c = en.getValue();
                boolean all = c[1] > 0 && c[0] == c[1];
                rep.append(String.format(Locale.ROOT, "  %4d ms apart: %d/%d%s%s%n", en.getKey(), c[0], c[1],
                    c[2] > 0 ? " (" + c[2] + " lost: first note silent)" : "", all ? "" : c[0] == 0 ? "  silent" : "  <- sometimes"));
                if (c[1] == 0) continue;
                if (all && !broken) cd = en.getKey();
                if (!all) { broken = true; if (lastSilent < 0) lastSilent = en.getKey(); }
            }
            String line;
            if (cd > 0) {
                if (o.apply()) { cooldown.set(cd); learnedCooldown = 0; }
                line = String.format(Locale.ROOT, "Cooldown: notes %d ms apart always play%s: click-cooldown-ms %s %d (+ safety-margin-ms)",
                    cd, lastSilent > 0 ? ", " + lastSilent + " not always" : "", o.apply() ? "set to" : "would be", cd);
            } else {
                line = "Cooldown test unclear (the second note never played every time): click-cooldown-ms left at " + cooldown.get();
            }
            rep.append(line).append("\n");
            summary.add(line);
        }

        // delay, and how much it jitters (for safety-margin-ms)
        List<Long> d = new ArrayList<>(calibDelays);
        java.util.Collections.sort(d);
        long delay = d.isEmpty() ? -1 : d.get(d.size() / 2);
        rep.append(String.format(Locale.ROOT, "%nSound comes back after: %s%n", delay < 0 ? "never heard" : delay + " ms (median of " + d.size() + ")"));
        if (d.size() >= 8) {
            long lo = d.get(d.size() / 10), hi = d.get(d.size() * 9 / 10);
            long jitter = (hi - lo) / 2;
            int m = (int) Math.max(5, Math.min(60, Math.round(jitter / 5.0) * 5));
            String line = String.format(Locale.ROOT, "Lag jitter: %d-%d ms (10%%-90%%): safety-margin-ms %s %d", lo, hi, o.apply() && o.margin() ? "set to" : "suggested", m);
            if (o.apply() && o.margin()) margin.set(m);
            rep.append(line).append("\n");
            if (o.margin()) summary.add(line);
        }

        // down: the furthest down a note still played, with every angle above it playing too
        if (o.down()) {
            double low = -1;
            boolean gapSeen = false;
            rep.append("\nLooking down (played?):\n");
            for (Step st : steps) {
                if (!st.what.equals("down")) continue;
                boolean ok = heard(st);
                rep.append(String.format(Locale.ROOT, "  %2.0f°: %s%n", st.angle, ok ? "played" : "silent"));
                if (ok && !gapSeen) low = st.angle;
                if (!ok) gapSeen = true;
            }
            String line;
            if (low >= 44) {
                if (o.apply()) lowestAngle.set(45.0);
                line = "Every angle down to 44° played: lowest-angle 45 (no limit)";
            } else if (low >= 10) {
                if (o.apply()) lowestAngle.set(low + 1);
                line = String.format(Locale.ROOT, "Notes play down to %.0f°, not below: lowest-angle %s %.0f", low, o.apply() ? "set to" : "would be", low + 1);
            } else {
                line = "Looking-down test unclear (even 10° stayed silent); lowest-angle left at " + lowestAngle.get();
            }
            rep.append(line).append("\n");
            summary.add(line);
        }

        // look-back: the fewest ticks with every quick note in tune (and every longer wait too)
        if (o.lookBack()) {
            rep.append("\nLook-back (notes in tune / sent):\n");
            int best = -1;
            for (int b = 3; b >= 0; b--) {
                int ok = 0, all = 0;
                for (Step st : steps) if (st.what.equals("back" + b)) { all++; if (inTune(st)) ok++; }
                rep.append(String.format(Locale.ROOT, "  %d tick%s: %d/%d%n", b, b == 1 ? "" : "s", ok, all));
                if (all > 0 && ok == all && (best == -1 || best == b + 1)) best = b;
            }
            String line;
            if (best >= 0) {
                // one tick to spare when the server lags
                int set = Math.min(5, best + 1);
                if (o.apply()) lookBack.set(set);
                line = String.format(Locale.ROOT, "Notes stay in tune with your look sent back after %d tick%s: look-back-ticks %s %d (one to spare)",
                    best, best == 1 ? "" : "s", o.apply() ? "set to" : "would be", set);
            } else {
                line = "Look-back test unclear (notes off even waiting 3 ticks): look-back-ticks left at " + lookBack.get();
            }
            rep.append(line).append("\n");
            summary.add(line);
        }

        // every note
        int notesOk = 0, notesAll = 0;
        StringBuilder noteRep = new StringBuilder();
        for (Step st : steps) {
            if (!st.what.startsWith("note")) continue;
            int n = Integer.parseInt(st.what.substring(4));
            notesAll++;
            boolean ok = heard(st);
            Double c = ok ? calibCents.get(st.at) : null;
            if (inTune(st)) notesOk++;
            noteRep.append(String.format(Locale.ROOT, "  %-3s (%2d) at %6.2f°: %s%n", noteName(n), n, st.angle,
                !ok || c == null ? "silent" : String.format(Locale.ROOT, "pitch %.3f, %+.0f cents%s", calibPitch.get(st.at), c, Math.abs(c) > 30 ? "  <- off" : "")));
        }
        if (notesAll > 0) {
            rep.append("\nEvery note:\n").append(noteRep);
            summary.add(String.format(Locale.ROOT, "Every note: %d of %d played in tune.", notesOk, notesAll));
        }
        rep.append(String.format(Locale.ROOT, "%nNow: wait %d ms between notes (click-cooldown-ms %d + safety-margin-ms %d), look-back-ticks %d, lowest-angle %.0f%n",
            cooldownMs(), cooldown.get(), margin.get(), lookBack.get(), lowestAngle.get()));
        try {
            Files.createDirectories(DIR);
            Files.writeString(CALIB, rep.toString(), StandardCharsets.UTF_8);
        } catch (IOException ignored) {}
        for (String s : summary) info("%s", s);
        info("Sound delay: %s. Full report: mining-master/horn-calibration.txt", delay < 0 ? "never heard" : delay + " ms");
        if (calibDone != null) calibDone.run();
    }

    @EventHandler
    private void onFrameCalib(meteordevelopment.meteorclient.events.render.Render2DEvent e) {
        if (calib != null && mc.player != null && mc.getConnection() != null) calibStep(System.currentTimeMillis());
    }

    @EventHandler
    private void onTickClicks(TickEvent.Pre e) {
        if (restoreTicks > 0 && --restoreTicks == 0) restoreLook();
        long now = System.currentTimeMillis();
        if (!clicks.isEmpty()) expireClicks(now);
        if (mc.player == null) return;
        // the server puts the instrument on cooldown after each note (the overlay on it): time it
        boolean on = onCooldown(hornStack());
        if (on && !cdWas) cdStart = now;
        else if (!on && cdWas && cdStart > 0) {
            long d = now - cdStart;
            if (d >= 50 && d <= 5000) measuredCooldown = d;
        }
        cdWas = on;
    }

    /** How far a heard pitch may be from the line and still count (cents). Wrongly matched clicks are 100+ off. */
    private static final double TRUST_CENTS = 30;

    @EventHandler(priority = EventPriority.LOWEST)
    private void onSound(PlaySoundEvent e) {
        if (clicks.isEmpty() || mc.player == null || e.sound == null) return;
        long now = System.currentTimeMillis();
        expireClicks(now);
        if (clicks.isEmpty()) return;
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
        // the oldest waiting click whose note this is; the ones before it got no sound
        Click c = null;
        for (Click k : clicks) {
            double ex = intercept - k.angle() * slope;
            if (ex > 0 && Math.abs(1200 * Math.log(pitch / ex) / Math.log(2)) <= 50) { c = k; break; }
        }
        if (c == null) c = clicks.peekFirst();
        while (!clicks.isEmpty()) {
            Click k = clicks.removeFirst();
            if (k == c) break;
            missed(k);
        }
        double expect = intercept - c.angle() * slope;
        double cents = expect > 0 ? 1200 * Math.log(pitch / expect) / Math.log(2) : Double.NaN;
        if (c.ours() && calib != null) { calibHeard.add(c.at()); calibDelays.add(now - c.at()); calibCents.put(c.at(), cents); calibPitch.put(c.at(), (double) pitch); }
        if (c.ours() && playing) hlog("  HEARD %s for %.2f° (%+.0f cents) %d ms after sending", noteName(12 + 12 * Math.log(pitch) / Math.log(2)), c.angle(), cents, now - c.at());
        if (chatHeard.get()) info("%.1f° → %s (pitch %.3f, %+.0f cents from the line)", c.angle(), noteName(12 + 12 * Math.log(pitch) / Math.log(2)), pitch, cents);
        if (!learn.get()) return;
        // only the straight part of the line (past where it reaches 0.5 the pitch wraps), and only sounds that fit it
        if (c.angle() < UP || c.angle() > maxAngle() || pitch <= 0.5f || pitch >= 2f || !(Math.abs(cents) <= TRUST_CENTS)) return;
        float at = c.angle();
        heard.removeIf(o -> Math.round(o.angle() * 10) == Math.round(at * 10));
        heard.add(new Heard(at, pitch));
        refit();
        save();
    }

    /** Least squares line through what was heard. Only nudges the measured line (pitch = 1 - angle/90), never more. */
    private void refit() {
        slope = SLOPE0;
        intercept = INTERCEPT0;
        if (heard.size() < 20) return;
        double n = heard.size(), sx = 0, sy = 0, sxx = 0, sxy = 0;
        float lo = Float.MAX_VALUE, hi = -Float.MAX_VALUE;
        for (Heard h : heard) {
            sx += h.angle(); sy += h.pitch(); sxx += (double) h.angle() * h.angle(); sxy += (double) h.angle() * h.pitch();
            lo = Math.min(lo, h.angle()); hi = Math.max(hi, h.angle());
        }
        double d = n * sxx - sx * sx;
        if (hi - lo < 60 || d == 0) return;
        double m = (n * sxy - sx * sy) / d; // pitch per degree (negative)
        double c = (sy - m * sx) / n;
        if (Math.abs(-m - SLOPE0) > SLOPE0 * 0.01 || Math.abs(c - INTERCEPT0) > 0.005) return;
        slope = -m;
        intercept = c;
    }

    /** Within TRUST_CENTS of the measured line. */
    private static boolean fitsLine(float angle, float pitch) {
        double expect = INTERCEPT0 - angle * SLOPE0;
        return expect > 0 && Math.abs(1200 * Math.log(pitch / expect) / Math.log(2)) <= TRUST_CENTS;
    }

    private void load() {
        if (loaded) return;
        loaded = true;
        int dropped = 0;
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
                    if (!fitsLine(angle, pitch)) { dropped++; continue; } // matched to the wrong click
                    heard.add(new Heard(angle, pitch));
                }
            }
        } catch (IOException | RuntimeException ex) {
            Notices.warn(this, "Couldn't read %s: %s", LEARNED.getFileName(), String.valueOf(ex.getMessage()));
        }
        if (dropped > 0) save(); // the file without the clicks that were matched to the wrong sound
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
        return String.format(Locale.ROOT, "pitch = %.4f - angle × %.5f (%d clicks learned): F#5 at %.1f°, F#4 at %.1f°, F#3 at %.1f°. Notes at least %d ms apart%s. Instrument cooldown seen: %s.",
            intercept, slope, heard.size(), (intercept - 2) / slope, (intercept - 1) / slope, maxAngle(), cooldownMs(),
            learnedCooldown > cooldown.get() && autoCooldown.get() ? " (learned)" : "", measuredCooldown > 0 ? measuredCooldown + " ms" : "not yet");
    }
}
