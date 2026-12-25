package com.sacdj.reachthrough.hud;

import com.sacdj.reachthrough.ActivationWatchdog;
import meteordevelopment.meteorclient.events.meteor.KeyInputEvent;
import meteordevelopment.meteorclient.events.meteor.MouseClickEvent;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.KeybindSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.hud.Hud;
import meteordevelopment.meteorclient.systems.hud.HudElement;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import meteordevelopment.meteorclient.utils.misc.input.KeyAction;
import meteordevelopment.orbit.EventHandler;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * A "Hide Key" settings group on every HUD element (ours and Asteroid's): a key that toggles the element on/off
 * (saved like the element's own on/off), or hides / shows it only while held. The HUD editor still shows everything.
 */
public final class HudHideKeys {
    public enum Mode { Toggle, HoldToHide, HoldToShow }

    private record Keys(SettingGroup group, Setting<Keybind> key, Setting<Mode> mode) {}

    private static final Map<HudElement, Keys> KEYS = new WeakHashMap<>();
    static final String GROUP = "Hide Key";

    /** Called at the end of every HudElement constructor. */
    public static void add(HudElement e) {
        SettingGroup g = e.settings.createGroup(GROUP);
        Setting<Keybind> key = g.add(new KeybindSetting.Builder()
            .name("hide-key")
            .description("Key for this HUD element. None = no key.")
            .defaultValue(Keybind.none())
            .build());
        Setting<Mode> mode = g.add(new EnumSetting.Builder<Mode>()
            .name("hide-key-mode")
            .description("Toggle: each press turns the element off / on. HoldToHide: hidden while the key is held. HoldToShow: only shown while the key is held.")
            .defaultValue(Mode.Toggle)
            .build());
        synchronized (KEYS) { KEYS.put(e, new Keys(g, key, mode)); }
    }

    private static Keys keys(HudElement e) {
        Keys k;
        synchronized (KEYS) { k = KEYS.get(e); }
        if (k == null) return null;
        // Subclasses add their own groups after the HudElement constructor: keep ours at the bottom.
        var groups = e.settings.groups;
        if (!groups.isEmpty() && groups.get(groups.size() - 1) != k.group() && groups.remove(k.group())) groups.add(k.group());
        return k;
    }

    /** Whether the HUD draws this element (replaces its plain isActive() check outside the editor). */
    public static boolean shown(HudElement e) {
        if (!e.isActive()) return false;
        if (com.sacdj.reachthrough.OnlyOnPlot.hudHidden(e)) return false;
        Keys k = keys(e);
        if (k == null || !k.key().get().isSet() || k.mode().get() == Mode.Toggle) return true;
        boolean held = ActivationWatchdog.keysFree() && k.key().get().isPressed();
        return k.mode().get() == Mode.HoldToHide ? !held : held;
    }

    private static void toggle(java.util.function.Predicate<Keybind> matches) {
        if (!ActivationWatchdog.keysFree()) return;
        Hud hud = Hud.get();
        if (hud == null) return;
        for (HudElement e : hud) {
            Keys k = keys(e);
            if (k != null && k.mode().get() == Mode.Toggle && k.key().get().isSet() && matches.test(k.key().get())) e.toggle();
        }
    }

    public static final Object LISTENER = new Object() {
        @EventHandler
        private void onKey(KeyInputEvent event) {
            if (event.action == KeyAction.Press) toggle(kb -> kb.matches(event.input));
        }

        @EventHandler
        private void onMouse(MouseClickEvent event) {
            if (event.action == KeyAction.Press) toggle(kb -> kb.matches(event.input));
        }
    };
}
