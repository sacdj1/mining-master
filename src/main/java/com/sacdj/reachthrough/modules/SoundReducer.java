package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.ReachThroughAddon;
import com.sacdj.reachthrough.mixin.AbstractSoundInstanceAccessor;
import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.PlaySoundEvent;
import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.WindowScreen;
import meteordevelopment.meteorclient.gui.widgets.WWidget;
import meteordevelopment.meteorclient.gui.widgets.containers.WHorizontalList;
import meteordevelopment.meteorclient.gui.widgets.containers.WTable;
import meteordevelopment.meteorclient.gui.widgets.containers.WVerticalList;
import meteordevelopment.meteorclient.gui.widgets.input.WDropdown;
import meteordevelopment.meteorclient.gui.widgets.input.WIntEdit;
import meteordevelopment.meteorclient.gui.widgets.input.WTextBox;
import meteordevelopment.meteorclient.gui.widgets.pressable.WButton;
import meteordevelopment.meteorclient.gui.widgets.pressable.WMinus;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.Systems;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.*;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Turns chosen sounds down (or off) instead of all-or-nothing blocking, each with its own volume.
 *
 * An entry's sound text matches any sound whose id contains it ("note_block" = all note block sounds).
 * Optional CONDITIONS narrow it to one situation, e.g. "only when a chest appeared next to the sound" or "only when
 * chat just said 'Treasure'". The client can't see why the server played a sound, so conditions look at what was
 * happening around it: chat / action bar text just before, blocks at or freshly placed near the sound, entities
 * near it, its category, pitch and distance. Several entries for the same sound are fine: the most specific one
 * whose conditions all hold wins.
 */
@Works(Works.Where.Anywhere)
public class SoundReducer extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Integer> defaultVolume = sgGeneral.add(new IntSetting.Builder()
        .name("new-sound-volume")
        .description("Volume (%) a sound gets when you add it. Change each one in the list.")
        .defaultValue(25)
        .range(0, 100)
        .sliderRange(0, 100)
        .build()
    );

    private final Setting<Integer> recentCount = sgGeneral.add(new IntSetting.Builder()
        .name("recent-sounds")
        .description("How many recently heard sounds the panel lists.")
        .defaultValue(15)
        .range(0, 50)
        .sliderRange(0, 50)
        .build()
    );

    /** One entry per line, see Entry.text(). Edited through the panel. */
    private final Setting<List<String>> entries = sgGeneral.add(new StringListSetting.Builder()
        .name("sounds")
        .description("Raw storage. Use the panel instead.")
        .visible(() -> false)
        .build()
    );

    // ---------------------------------------------------------------- what's going on around sounds

    private record Timed(String text, long time) {}
    private record Changed(BlockPos pos, String block, long time) {}

    /** What was around one sound when it played. */
    private record Context(String id, String source, float pitch, double dist, Vec3 pos,
                           List<String> blocks, List<String> changed, List<String> entities, List<String> chat, List<String> actionbar) {
        String summary() {
            StringBuilder sb = new StringBuilder(source.toLowerCase(Locale.ROOT)).append(String.format(" pitch %.2f, %.0fm", pitch, dist));
            if (!changed.isEmpty()) sb.append(", placed: ").append(changed.get(0));
            else if (!blocks.isEmpty()) sb.append(", at: ").append(blocks.get(0));
            if (!entities.isEmpty()) sb.append(", near: ").append(entities.get(0));
            if (!chat.isEmpty()) sb.append(", chat: \"").append(cut(chat.get(chat.size() - 1), 30)).append('"');
            return sb.toString();
        }
    }

    private static String cut(String s, int n) { return s.length() <= n ? s : s.substring(0, n) + "..."; }

    private static final ArrayDeque<Timed> CHAT = new ArrayDeque<>();
    private static final ArrayDeque<Timed> ACTIONBAR = new ArrayDeque<>();
    private static final ArrayDeque<Changed> CHANGES = new ArrayDeque<>();
    private static final long KEEP_MS = 10_000;

    /** Recently played sounds (id -> what was around it the last time), newest last. */
    private static final LinkedHashMap<String, Context> RECENT = new LinkedHashMap<>();
    /** Test sounds played from the panel: not reduced again. */
    private static final Set<SoundInstance> TESTS = Collections.newSetFromMap(new IdentityHashMap<>());

    private static void push(ArrayDeque<Timed> q, String text) {
        if (text == null || text.isBlank()) return;
        long now = System.currentTimeMillis();
        synchronized (q) {
            q.addLast(new Timed(text, now));
            while (q.size() > 200 || (!q.isEmpty() && now - q.peekFirst().time() > KEEP_MS)) q.pollFirst();
        }
    }

    private static void changed(BlockPos pos, BlockState state) {
        if (state.isAir()) return;
        long now = System.currentTimeMillis();
        synchronized (CHANGES) {
            CHANGES.addLast(new Changed(pos.immutable(), BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath(), now));
            while (CHANGES.size() > 4000 || (!CHANGES.isEmpty() && now - CHANGES.peekFirst().time() > KEEP_MS)) CHANGES.pollFirst();
        }
    }

    private static List<String> since(ArrayDeque<Timed> q, long from) {
        List<String> out = new ArrayList<>();
        synchronized (q) {
            for (Timed t : q) if (t.time() >= from) out.add(t.text());
        }
        return out;
    }

    /** Everything around a sound, looking back windowMs and within radius blocks of it. */
    private Context context(SoundInstance s, long windowMs, double radius) {
        long from = System.currentTimeMillis() - windowMs;
        Vec3 pos = new Vec3(s.getX(), s.getY(), s.getZ());
        double dist = mc.player == null ? 0 : (s.isRelative() ? 0 : mc.player.position().distanceTo(pos));
        LinkedHashSet<String> blocks = new LinkedHashSet<>(), changed = new LinkedHashSet<>(), ents = new LinkedHashSet<>();
        if (mc.level != null && !s.isRelative()) {
            BlockPos c = BlockPos.containing(pos);
            int r = (int) Math.ceil(radius);
            // The block the sound is at first, then around it.
            BlockState here = mc.level.getBlockState(c);
            if (!here.isAir()) blocks.add(BuiltInRegistries.BLOCK.getKey(here.getBlock()).getPath());
            for (BlockPos p : BlockPos.betweenClosed(c.offset(-r, -r, -r), c.offset(r, r, r))) {
                if (p.distToCenterSqr(pos) > (radius + 0.5) * (radius + 0.5)) continue;
                BlockState st = mc.level.getBlockState(p);
                if (!st.isAir()) blocks.add(BuiltInRegistries.BLOCK.getKey(st.getBlock()).getPath());
            }
            synchronized (CHANGES) {
                for (Changed ch : CHANGES) {
                    if (ch.time() >= from && ch.pos().distToCenterSqr(pos) <= (radius + 0.5) * (radius + 0.5)) changed.add(ch.block());
                }
            }
            for (Entity e : mc.level.getEntities((Entity) null, new AABB(pos, pos).inflate(radius))) {
                if (e == mc.player) continue;
                ents.add(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath());
                String n = e.getName().getString();
                if (!n.isBlank()) ents.add(n);
            }
        }
        // Raw pitch field: getPitch() needs the sound resolved, which hasn't happened yet when it's played.
        float pitch = s instanceof AbstractSoundInstanceAccessor acc ? acc.reachthrough$getPitch() : 1f;
        return new Context(s.getIdentifier().toString(), s.getSource().name(), pitch, dist, pos,
            new ArrayList<>(blocks), new ArrayList<>(changed), new ArrayList<>(ents), since(CHAT, from), since(ACTIONBAR, from));
    }

    public SoundReducer() {
        super(ReachThroughAddon.CATEGORY, "sound-reducer",
            "Turn chosen sounds down (or mute them), each with its own volume - optionally only in a certain situation.");
        // Always listening (module on or off), so Recently heard and the conditions have something to look at.
        MeteorClient.EVENT_BUS.subscribe(new Object() {
            @EventHandler(priority = EventPriority.HIGHEST)
            private void onAnySound(PlaySoundEvent event) {
                if (event.sound == null || TESTS.contains(event.sound)) return;
                Context c;
                try {
                    c = context(event.sound, 1500, 2);
                } catch (Throwable t) {
                    return;
                }
                synchronized (RECENT) {
                    RECENT.remove(c.id());
                    RECENT.put(c.id(), c);
                    while (RECENT.size() > 50) RECENT.remove(RECENT.keySet().iterator().next());
                }
            }

            @EventHandler
            private void onPacket(PacketEvent.Receive event) {
                try {
                    switch (event.packet) {
                        case ClientboundSystemChatPacket p -> push(p.overlay() ? ACTIONBAR : CHAT, p.content().getString());
                        case ClientboundSetActionBarTextPacket p -> push(ACTIONBAR, p.text().getString());
                        case ClientboundPlayerChatPacket p -> push(CHAT, p.body().content());
                        case ClientboundDisguisedChatPacket p -> push(CHAT, p.message().getString());
                        case ClientboundBlockUpdatePacket p -> changed(p.getPos(), p.getBlockState());
                        case ClientboundSectionBlocksUpdatePacket p -> p.runUpdates(SoundReducer::changed);
                        default -> {}
                    }
                } catch (Throwable ignored) {
                }
            }
        });
    }

    // ---------------------------------------------------------------- entries

    /**
     * Stored as "sound = volume | source=block ; chat=text ; actionbar=text ; block=chest ; entity=text ;
     * radius=2 ; window=1500 ; dist=0-16 ; pitch=0.5-1.2". Empty / missing condition = don't care.
     */
    private static final class Entry {
        String key;
        int volume;
        String source = "", chat = "", actionbar = "", block = "", entity = "";
        int radius = 2, windowMs = 1500;
        int distMin = 0, distMax = 0;         // 0 = no limit
        float pitchMin = 0, pitchMax = 0;     // 0 = no limit

        Entry(String key, int volume) {
            this.key = key;
            this.volume = volume;
        }

        int conditions() {
            int n = 0;
            for (String s : new String[] {source, chat, actionbar, block, entity}) if (!s.isEmpty()) n++;
            if (distMin > 0 || distMax > 0) n++;
            if (pitchMin > 0 || pitchMax > 0) n++;
            return n;
        }

        boolean needsWorld() { return !block.isEmpty() || !entity.isEmpty(); }

        String conditionText() {
            List<String> c = new ArrayList<>();
            if (!source.isEmpty()) c.add("source=" + source);
            if (!chat.isEmpty()) c.add("chat=" + chat);
            if (!actionbar.isEmpty()) c.add("actionbar=" + actionbar);
            if (!block.isEmpty()) c.add("block=" + block);
            if (!entity.isEmpty()) c.add("entity=" + entity);
            if (needsWorld() && radius != 2) c.add("radius=" + radius);
            if ((!chat.isEmpty() || !actionbar.isEmpty() || !block.isEmpty()) && windowMs != 1500) c.add("window=" + windowMs);
            if (distMin > 0 || distMax > 0) c.add("dist=" + distMin + "-" + distMax);
            if (pitchMin > 0 || pitchMax > 0) c.add("pitch=" + pitchMin + "-" + pitchMax);
            return String.join(" ; ", c);
        }

        String text() {
            String c = conditionText();
            return key + " = " + volume + (c.isEmpty() ? "" : " | " + c);
        }

        static Entry parse(String line, int defVol) {
            String main = line, conds = "";
            int bar = line.indexOf('|');
            if (bar >= 0) {
                main = line.substring(0, bar);
                conds = line.substring(bar + 1);
            }
            int eq = main.lastIndexOf('=');
            String key = clean(eq < 0 ? main : main.substring(0, eq));
            int vol = defVol;
            if (eq >= 0) {
                try {
                    vol = Math.round(Float.parseFloat(main.substring(eq + 1).replace("%", "").trim()));
                } catch (NumberFormatException ignored) {}
            }
            Entry e = new Entry(key, Math.max(0, Math.min(100, vol)));
            for (String part : conds.split(";")) {
                int k = part.indexOf('=');
                if (k < 0) continue;
                String name = part.substring(0, k).trim().toLowerCase(Locale.ROOT), v = part.substring(k + 1).trim();
                try {
                    switch (name) {
                        case "source" -> e.source = v.toUpperCase(Locale.ROOT);
                        case "chat" -> e.chat = v;
                        case "actionbar" -> e.actionbar = v;
                        case "block" -> e.block = v.toLowerCase(Locale.ROOT);
                        case "entity" -> e.entity = v;
                        case "radius" -> e.radius = Integer.parseInt(v);
                        case "window" -> e.windowMs = Integer.parseInt(v);
                        case "dist" -> { String[] r = v.split("-"); e.distMin = Integer.parseInt(r[0].trim()); e.distMax = r.length > 1 ? Integer.parseInt(r[1].trim()) : 0; }
                        case "pitch" -> { String[] r = v.split("-"); e.pitchMin = Float.parseFloat(r[0].trim()); e.pitchMax = r.length > 1 ? Float.parseFloat(r[1].trim()) : 0; }
                        default -> {}
                    }
                } catch (RuntimeException ignored) {}
            }
            return e;
        }

        boolean holds(Context c) {
            if (!source.isEmpty() && !source.equalsIgnoreCase(c.source())) return false;
            if (!chat.isEmpty() && c.chat().stream().noneMatch(t -> containsIgnoreCase(t, chat))) return false;
            if (!actionbar.isEmpty() && c.actionbar().stream().noneMatch(t -> containsIgnoreCase(t, actionbar))) return false;
            if (!block.isEmpty() && c.blocks().stream().noneMatch(t -> t.contains(block)) && c.changed().stream().noneMatch(t -> t.contains(block))) return false;
            if (!entity.isEmpty() && c.entities().stream().noneMatch(t -> containsIgnoreCase(t, entity))) return false;
            if (distMin > 0 && c.dist() < distMin) return false;
            if (distMax > 0 && c.dist() > distMax) return false;
            if (pitchMin > 0 && c.pitch() < pitchMin - 0.001f) return false;
            return !(pitchMax > 0 && c.pitch() > pitchMax + 0.001f);
        }
    }

    private static boolean containsIgnoreCase(String hay, String needle) {
        return hay.toLowerCase(Locale.ROOT).contains(needle.toLowerCase(Locale.ROOT));
    }

    private static String clean(String key) {
        String k = key.trim().toLowerCase(Locale.ROOT);
        return k.startsWith("minecraft:") ? k.substring("minecraft:".length()) : k;
    }

    private List<String> parsedFrom = List.of();
    private List<Entry> parsed = new ArrayList<>();

    private List<Entry> list() {
        if (!entries.get().equals(parsedFrom)) {
            List<Entry> out = new ArrayList<>();
            for (String line : entries.get()) {
                Entry e = Entry.parse(line, defaultVolume.get());
                if (!e.key.isEmpty()) out.add(e);
            }
            parsed = out;
            parsedFrom = new ArrayList<>(entries.get());
        }
        return parsed;
    }

    private void store() {
        List<String> raw = new ArrayList<>();
        for (Entry e : parsed) raw.add(e.text());
        parsedFrom = new ArrayList<>(raw);
        entries.set(raw);
        try {
            Systems.save();
        } catch (Throwable ignored) {
        }
    }

    private Entry add(String key) {
        String k = clean(key);
        if (k.isEmpty()) return null;
        Entry e = new Entry(k, defaultVolume.get());
        list().add(e);
        store();
        return e;
    }

    /** The entry for this sound: among entries whose text is in its id and whose conditions hold, the one with the
     *  most conditions, then the longest text. Context is only worked out if some candidate has conditions. */
    private Entry match(SoundInstance s, String id) {
        String lid = id.toLowerCase(Locale.ROOT);
        Entry best = null;
        Context ctx = null;
        long window = 0;
        double radius = 0;
        for (Entry e : list()) {
            if (!lid.contains(e.key) || e.conditions() == 0) continue;
            window = Math.max(window, e.windowMs);
            radius = Math.max(radius, e.radius);
        }
        for (Entry e : list()) {
            if (!lid.contains(e.key)) continue;
            if (e.conditions() > 0) {
                if (s == null) continue;
                if (ctx == null) ctx = context(s, window, radius);
                // Each entry's own window/radius: re-check with its own numbers when they differ.
                Context own = e.windowMs == window && e.radius == radius ? ctx : context(s, e.windowMs, e.radius);
                if (!e.holds(own)) continue;
            }
            if (best == null || e.conditions() > best.conditions()
                || (e.conditions() == best.conditions() && e.key.length() > best.key.length())) best = e;
        }
        return best;
    }

    // ---------------------------------------------------------------- reducing

    @EventHandler(priority = EventPriority.LOW)
    private void onPlaySound(PlaySoundEvent event) {
        if (event.isCancelled() || event.sound == null || TESTS.remove(event.sound)) return;
        Entry e;
        try {
            e = match(event.sound, event.sound.getIdentifier().toString());
        } catch (Throwable t) {
            return;
        }
        if (e == null || e.volume >= 100) return;
        if (e.volume <= 0 || !(event.sound instanceof AbstractSoundInstanceAccessor acc)) {
            event.cancel();
            return;
        }
        acc.reachthrough$setVolume(acc.reachthrough$getVolume() * e.volume / 100f);
    }

    private void test(String key, int volume) {
        if (mc.getSoundManager() == null || volume <= 0) return;
        Identifier loc = Identifier.tryParse(key.contains(":") ? key : "minecraft:" + key);
        if (loc == null) return;
        SoundInstance s = SimpleSoundInstance.forUI(SoundEvent.createVariableRangeEvent(loc), 1f, volume / 100f);
        TESTS.add(s);
        mc.getSoundManager().play(s);
    }

    // ---------------------------------------------------------------- panel

    private WVerticalList panel;
    private GuiTheme panelTheme;

    @Override
    public WWidget getWidget(GuiTheme theme) {
        panelTheme = theme;
        panel = theme.verticalList();
        fill();
        return panel;
    }

    private void refresh() {
        if (panel != null) {
            panel.clear();
            fill();
        }
    }

    private void openEditor(Entry e) {
        EntryScreen s = new EntryScreen(panelTheme, e);
        s.onClosed(this::refresh);
        mc.gui.setScreen(s);
    }

    private void fill() {
        GuiTheme theme = panelTheme;
        List<Entry> l = list();

        panel.add(theme.label("Each sound plays at its own volume (0 = muted). A sound matches if its id contains the text. "
            + "\"Situation\" limits an entry to when something else happened around the sound (chat text, a block appearing, ...).", 480));

        WTable table = panel.add(theme.table()).expandX().widget();
        if (l.isEmpty()) {
            table.add(theme.label("No sounds yet - add one from \"Recently heard\" below, or type part of its id."));
            table.row();
        }
        for (Entry e : new ArrayList<>(l)) {
            table.add(theme.label(e.key)).expandCellX();
            WIntEdit vol = table.add(theme.intEdit(e.volume, 0, 100, 0, 100)).minWidth(150).widget();
            Runnable apply = () -> { e.volume = vol.get(); store(); };
            vol.action = apply;
            vol.actionOnRelease = apply;
            table.add(theme.label("%"));
            String cond = e.conditionText();
            WButton sit = table.add(theme.button(cond.isEmpty() ? "Always" : cut(cond, 28))).widget();
            sit.tooltip = cond.isEmpty() ? "Applies every time this sound plays. Click to limit it to a situation." : cond;
            sit.action = () -> openEditor(e);
            WButton t = table.add(theme.button("Test")).widget();
            t.tooltip = "Play it at this volume (only works for exact sound ids).";
            t.action = () -> test(e.key, e.volume);
            WMinus del = table.add(theme.minus()).widget();
            del.action = () -> { list().remove(e); store(); refresh(); };
            table.row();
        }

        WHorizontalList addRow = panel.add(theme.horizontalList()).expandX().widget();
        WTextBox box = addRow.add(theme.textBox("", "sound id or part of it")).expandX().widget();
        addRow.add(theme.button("Add")).widget().action = () -> { add(box.get()); refresh(); };
        WButton pick = addRow.add(theme.button("Pick from list...")).widget();
        pick.tooltip = "Choose from Minecraft's sound list (server resource-pack sounds aren't in it: use Recently heard for those).";
        pick.action = () -> {
            Setting<List<SoundEvent>> tmp = new SoundEventListSetting.Builder().name("sounds").build();
            var scr = new meteordevelopment.meteorclient.gui.screens.settings.SoundEventListSettingScreen(theme, tmp);
            scr.onClosed(() -> {
                for (SoundEvent s : tmp.get()) add(s.location().toString());
                refresh();
            });
            mc.gui.setScreen(scr);
        };

        if (recentCount.get() <= 0) return;
        panel.add(theme.horizontalSeparator("Recently heard (newest first)")).expandX();
        List<Context> recent;
        synchronized (RECENT) {
            recent = new ArrayList<>(RECENT.values());
        }
        Collections.reverse(recent);
        WTable rt = panel.add(theme.table()).expandX().widget();
        int shown = 0;
        for (Context c : recent) {
            if (shown++ >= recentCount.get()) break;
            Entry m = match(null, c.id());
            rt.add(theme.label(clean(c.id()))).expandCellX();
            rt.add(theme.label(cut(c.summary(), 70)));
            WButton r = rt.add(theme.button(m == null ? "Reduce" : "Always " + m.volume + "%")).widget();
            r.tooltip = "Turn this sound down every time it plays.";
            r.action = () -> { add(c.id()); refresh(); };
            WButton rs = rt.add(theme.button("Only like this...")).widget();
            rs.tooltip = "Turn it down only in this situation: starts filled in with what was around it this time - keep the parts that matter.";
            rs.action = () -> {
                Entry e = add(c.id());
                if (e == null) return;
                e.source = c.source();
                if (!c.changed().isEmpty()) e.block = c.changed().get(0);
                if (!c.chat().isEmpty()) e.chat = cut(c.chat().get(c.chat().size() - 1), 40).replace("...", "");
                store();
                openEditor(e);
            };
            rt.row();
        }
        if (recent.isEmpty()) {
            rt.add(theme.label("Nothing heard yet."));
            rt.row();
        }
        panel.add(theme.button("Refresh")).widget().action = this::refresh;
    }

    /** One entry: volume and the situation it applies in. */
    private class EntryScreen extends WindowScreen {
        private final Entry e;

        EntryScreen(GuiTheme theme, Entry e) {
            super(theme, "Sound: " + cut(e.key, 40));
            this.e = e;
        }

        private WTextBox text(WTable t, String label, String value, String hint, java.util.function.Consumer<String> set) {
            t.add(theme.label(label));
            WTextBox b = t.add(theme.textBox(value, hint)).expandX().widget();
            b.action = () -> { set.accept(b.get().trim()); store(); };
            t.row();
            return b;
        }

        @Override
        public void initWidgets() {
            WTable t = add(theme.table()).expandX().widget();

            text(t, "Sound", e.key, "id or part of it", v -> e.key = clean(v));

            t.add(theme.label("Volume %"));
            WIntEdit vol = t.add(theme.intEdit(e.volume, 0, 100, 0, 100)).expandX().widget();
            vol.action = () -> { e.volume = vol.get(); store(); };
            t.row();

            t.add(theme.horizontalSeparator("Only when... (empty = don't care)")).expandX();
            t.row();

            t.add(theme.label("Category"));
            String[] sources = new String[SoundSource.values().length + 1];
            sources[0] = "Any";
            for (int i = 0; i < SoundSource.values().length; i++) sources[i + 1] = SoundSource.values()[i].name();
            WDropdown<String> src = t.add(theme.dropdown(sources, e.source.isEmpty() ? "Any" : e.source)).widget();
            src.action = () -> { e.source = "Any".equals(src.get()) ? "" : src.get(); store(); };
            t.row();

            text(t, "Chat just said", e.chat, "text in a chat message", v -> e.chat = v);
            text(t, "Action bar said", e.actionbar, "text in the action bar", v -> e.actionbar = v);
            text(t, "Block near sound", e.block, "e.g. chest (at, or just placed)", v -> e.block = v.toLowerCase(Locale.ROOT));
            text(t, "Entity near sound", e.entity, "type or name, e.g. armor_stand", v -> e.entity = v);

            t.add(theme.label("Near = within (blocks)"));
            WIntEdit rad = t.add(theme.intEdit(e.radius, 0, 16, 0, 8)).expandX().widget();
            rad.action = () -> { e.radius = rad.get(); store(); };
            t.row();

            t.add(theme.label("Just = within (ms)"));
            WIntEdit win = t.add(theme.intEdit(e.windowMs, 100, 10000, 100, 5000)).expandX().widget();
            win.action = () -> { e.windowMs = win.get(); store(); };
            t.row();

            t.add(theme.label("Distance from you (0 = any)"));
            WHorizontalList d = t.add(theme.horizontalList()).expandX().widget();
            d.add(theme.label("min"));
            WIntEdit dmin = d.add(theme.intEdit(e.distMin, 0, 256, true)).widget();
            dmin.action = () -> { e.distMin = dmin.get(); store(); };
            d.add(theme.label("max"));
            WIntEdit dmax = d.add(theme.intEdit(e.distMax, 0, 256, true)).widget();
            dmax.action = () -> { e.distMax = dmax.get(); store(); };
            t.row();

            text(t, "Pitch (0 = any)", (e.pitchMin > 0 || e.pitchMax > 0) ? e.pitchMin + "-" + e.pitchMax : "", "e.g. 0.5-0.8", v -> {
                try {
                    if (v.isEmpty()) { e.pitchMin = e.pitchMax = 0; return; }
                    String[] r = v.split("-");
                    e.pitchMin = Float.parseFloat(r[0].trim());
                    e.pitchMax = r.length > 1 ? Float.parseFloat(r[1].trim()) : e.pitchMin;
                } catch (RuntimeException ignored) {}
            });

            add(theme.label("What was around it last time: " + lastSeen(), 480));
            WHorizontalList b = add(theme.horizontalList()).widget();
            b.add(theme.button("Clear situation")).widget().action = () -> {
                e.source = e.chat = e.actionbar = e.block = e.entity = "";
                e.distMin = e.distMax = 0;
                e.pitchMin = e.pitchMax = 0;
                store();
                clear();
                initWidgets();
            };
            b.add(theme.button("Test")).widget().action = () -> test(e.key, e.volume);
        }

        private String lastSeen() {
            synchronized (RECENT) {
                for (Context c : RECENT.values()) {
                    if (c.id().toLowerCase(Locale.ROOT).contains(e.key)) {
                        String more = c.blocks().isEmpty() ? "" : " | blocks: " + String.join(", ", c.blocks().subList(0, Math.min(6, c.blocks().size())));
                        return c.summary() + more;
                    }
                }
            }
            return "not heard yet";
        }
    }

    @Override
    public String getInfoString() {
        return Integer.toString(entries.get().size());
    }
}
