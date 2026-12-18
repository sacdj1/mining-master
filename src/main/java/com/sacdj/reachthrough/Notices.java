package com.sacdj.reachthrough;

import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.hud.Hud;
import meteordevelopment.meteorclient.systems.hud.HudElement;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Messages modules show on their own (warnings, "can't mine that", key feedback): each such module gets a
 * show-messages setting, and while the Warnings HUD element is on they go there instead of chat / the action bar.
 * Replies to commands you type stay in chat.
 */
public final class Notices {
    private Notices() {}

    public enum Kind { Warning, Info }

    /** One HUD line; count goes up when the same message repeats while it's still shown. */
    public static final class Entry {
        public final String module, text;
        public final Kind kind;
        public long at;
        public int count = 1;
        Entry(String module, String text, Kind kind) { this.module = module; this.text = text; this.kind = kind; at = System.currentTimeMillis(); }
    }

    private static final List<Entry> ENTRIES = new ArrayList<>();
    private static final Map<Module, Setting<Boolean>> SHOW = new IdentityHashMap<>();
    private static final Map<Module, Setting<Boolean>> ONCE = new IdentityHashMap<>();
    private static final Map<Module, Setting<Double>> PAUSE = new IdentityHashMap<>();
    /** module title + text -> when it was last shown (for warn-only-once and repeat-pause). */
    private static final Map<String, Long> LAST_SHOWN = new java.util.HashMap<>();
    private static Object lastLevel;

    /** Adds the Messages group (show-messages) to each module of these classes. Call after the modules are added. */
    public static void install(Class<?>... classes) {
        for (Module m : Modules.get().getAll()) {
            boolean match = false;
            for (Class<?> c : classes) if (c.isInstance(m)) { match = true; break; }
            if (!match || SHOW.containsKey(m)) continue;
            SettingGroup g = m.settings.createGroup("Messages");
            SHOW.put(m, g.add(new BoolSetting.Builder()
                .name("show-messages")
                .description("Show this module's warnings and notices. They go to the Warnings HUD element while it's on, otherwise to chat / the action bar.")
                .defaultValue(true)
                .build()));
            Setting<Boolean> show = SHOW.get(m);
            ONCE.put(m, g.add(new BoolSetting.Builder()
                .name("warn-only-once")
                .description("Show each different message only once (until you join a server or world again).")
                .defaultValue(false)
                .visible(show::get)
                .build()));
            PAUSE.put(m, g.add(new meteordevelopment.meteorclient.settings.DoubleSetting.Builder()
                .name("repeat-pause")
                .description("After a message is shown, the same message stays quiet for this many seconds. 0 = no pause.")
                .defaultValue(0)
                .min(0)
                .sliderRange(0, 300)
                .visible(() -> show.get() && !ONCE.get(m).get())
                .build()));
        }
    }

    /** warn-only-once / repeat-pause: whether this message may show now (and remember that it did). */
    private static synchronized boolean allowedAgain(Module m, String text) {
        if (m == null) return true;
        Object level = Minecraft.getInstance().level;
        if (level != lastLevel) { lastLevel = level; LAST_SHOWN.clear(); } // new server / world: start over
        Setting<Boolean> once = ONCE.get(m);
        Setting<Double> pause = PAUSE.get(m);
        boolean o = once != null && once.get();
        double p = pause == null ? 0 : pause.get();
        if (!o && p <= 0) return true;
        String key = m.name + "|" + text;
        long now = System.currentTimeMillis();
        Long last = LAST_SHOWN.get(key);
        if (last != null && (o || now - last < p * 1000)) return false;
        LAST_SHOWN.put(key, now);
        return true;
    }

    /** Whether messages currently go to the Warnings HUD element. */
    public static boolean hudOn() { return activeHud() != null; }

    public static boolean shows(Module m) {
        Setting<Boolean> s = m == null ? null : SHOW.get(m);
        return s == null || s.get();
    }

    public static void warn(Module m, String fmt, Object... args) { send(m, fmt(fmt, args), Kind.Warning, false); }

    public static void info(Module m, String fmt, Object... args) { send(m, fmt(fmt, args), Kind.Info, false); }

    /** Was an action-bar message: the action bar is the fallback instead of chat. Text has no module prefix. */
    public static void overlay(Module m, String text) { send(m, text, Kind.Info, true); }

    private static String fmt(String fmt, Object... args) {
        return args.length == 0 ? fmt : String.format(fmt, args);
    }

    private static void send(Module m, String text, Kind kind, boolean actionBar) {
        if (!shows(m) || !allowedAgain(m, text)) return;
        WarningsHudSettings hud = activeHud();
        if (hud != null) {
            add(m == null ? "" : m.title, text, kind);
            if (!hud.alsoInChat()) return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (actionBar) {
            if (mc.player != null) mc.player.sendOverlayMessage(Component.literal((m == null ? "" : m.title + ": ") + text));
        } else if (m != null) {
            if (kind == Kind.Warning) m.warning("%s", text); else m.info("%s", text);
        } else meteordevelopment.meteorclient.utils.player.ChatUtils.info("%s", text);
    }

    private static synchronized void add(String module, String text, Kind kind) {
        String plain = text.replaceAll("§.", "");
        for (Entry e : ENTRIES) {
            if (e.module.equals(module) && e.text.equals(plain)) { e.count++; e.at = System.currentTimeMillis(); ENTRIES.remove(e); ENTRIES.add(e); return; }
        }
        ENTRIES.add(new Entry(module, plain, kind));
        while (ENTRIES.size() > 50) ENTRIES.remove(0);
    }

    /** Entries still within their time, oldest first. */
    public static synchronized List<Entry> entries(long lifeMs) {
        long now = System.currentTimeMillis();
        ENTRIES.removeIf(e -> now - e.at > lifeMs);
        return new ArrayList<>(ENTRIES);
    }

    public static synchronized void clear() { ENTRIES.clear(); }

    /** What the HUD element exposes to the routing. */
    public interface WarningsHudSettings { boolean alsoInChat(); }

    private static WarningsHudSettings activeHud() {
        Hud hud = Hud.get();
        if (hud == null || !hud.active) return null;
        for (HudElement e : hud) if (e.isActive() && e instanceof WarningsHudSettings w) return w;
        return null;
    }

    /** Puts the Warnings HUD element on screen once per install (a marker file remembers it, so removing it sticks). */
    public static void addHudOnce() {
        Path marker = FabricLoader.getInstance().getGameDir().resolve("mining-master").resolve("warnings-hud-default-on");
        if (Files.exists(marker)) return;
        Hud hud = Hud.get();
        if (hud == null) return;
        try {
            Files.createDirectories(marker.getParent());
            Files.writeString(marker, "The Warnings HUD element was added once by default. Delete this file to have it added again next launch.\n");
        } catch (java.io.IOException e) {
            return;
        }
        for (HudElement e : hud) if (e instanceof WarningsHudSettings) return; // already there
        Minecraft mc = Minecraft.getInstance();
        int w = mc.getWindow() == null ? 400 : mc.getWindow().getGuiScaledWidth();
        hud.add(com.sacdj.reachthrough.hud.Huds.WARNINGS, Math.max(0, w / 2 - 90), 40);
    }
}
