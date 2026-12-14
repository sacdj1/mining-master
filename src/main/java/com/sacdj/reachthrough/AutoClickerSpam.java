package com.sacdj.reachthrough;

import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.player.AutoClicker;
import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.Minecraft;

/**
 * Auto Clicker only clicks while you hold the button, at a human pace: hold left / right click and it clicks
 * at up to 10 clicks a second with uneven gaps, let go and it stops. Vanilla's own click cooldowns still apply. Asteroid's own always-clicking modes are removed (their settings are taken out and
 * kept on Disabled).
 */
public final class AutoClickerSpam {
    private static AutoClicker module;
    private static Setting<Boolean> left, right;
    private static Setting<Integer> leftCps, rightCps;
    private static long nextLeft, nextRight;
    private static final java.util.Random RNG = new java.util.Random();
    /** Human limit. */
    private static final int MAX_CPS = 10;

    private AutoClickerSpam() {}

    public static void install() {
        AutoClicker ac = Modules.get().get(AutoClicker.class);
        if (ac == null) return;
        module = ac;
        // Take out the built-in click modes: this Auto Clicker never clicks on its own.
        java.util.Iterator<Setting<?>> it = ac.settings.getDefaultGroup().iterator();
        while (it.hasNext()) {
            String n = it.next().name;
            if (n.equals("mode-left") || n.equals("mode-right") || n.equals("delay-left") || n.equals("delay-right")) it.remove();
        }
        forceModesOff();
        SettingGroup g = ac.settings.createGroup("Hold To Spam");
        left = g.add(new BoolSetting.Builder()
            .name("hold-to-spam-left")
            .description("While you hold left click, keep clicking at about left-cps.")
            .defaultValue(true)
            .build());
        leftCps = g.add(new IntSetting.Builder()
            .name("left-cps")
            .description("Clicks per second while held (human range, at most 10). The gaps vary a little, like real clicking.")
            .defaultValue(8)
            .range(1, MAX_CPS)
            .sliderRange(1, MAX_CPS)
            .visible(() -> left.get())
            .build());
        right = g.add(new BoolSetting.Builder()
            .name("hold-to-spam-right")
            .description("While you hold right click, keep clicking at about right-cps.")
            .defaultValue(true)
            .build());
        rightCps = g.add(new IntSetting.Builder()
            .name("right-cps")
            .description("Clicks per second while held (human range, at most 10). The gaps vary a little, like real clicking.")
            .defaultValue(8)
            .range(1, MAX_CPS)
            .sliderRange(1, MAX_CPS)
            .visible(() -> right.get())
            .build());
        MeteorClient.EVENT_BUS.subscribe(new Listener());
    }

    /** Milliseconds to the next click: 1000/cps with a random spread (never faster than MAX_CPS). */
    private static long gap(int cps) {
        double base = 1000.0 / Math.min(MAX_CPS, Math.max(1, cps));
        double g = base * (1 + RNG.nextGaussian() * 0.12);
        return (long) Math.max(1000.0 / MAX_CPS, Math.min(base * 1.6, g));
    }

    /** Keeps Asteroid's own modes on Disabled (the setting objects still exist after being taken out of the GUI). */
    @SuppressWarnings("unchecked")
    private static void forceModesOff() {
        try {
            for (String f : new String[] {"leftClickMode", "rightClickMode"}) {
                java.lang.reflect.Field field = AutoClicker.class.getDeclaredField(f);
                field.setAccessible(true);
                Setting<AutoClicker.Mode> s = (Setting<AutoClicker.Mode>) field.get(module);
                if (s.get() != AutoClicker.Mode.Disabled) s.set(AutoClicker.Mode.Disabled);
            }
        } catch (ReflectiveOperationException ignored) {
        }
    }

    public static final class Listener {
        @EventHandler
        private void onTick(TickEvent.Post e) {
            Minecraft mc = Minecraft.getInstance();
            if (module == null) return;
            forceModesOff();
            long now = System.currentTimeMillis();
            if (!module.isActive() || mc.player == null) { nextLeft = nextRight = 0; return; }
            Setting<?> inScreens = module.settings.get("while-in-screens");
            if (mc.gui.screen() != null && !(inScreens != null && Boolean.TRUE.equals(inScreens.get()))) { nextLeft = nextRight = 0; return; }
            if (left.get() && mc.mouseHandler.isLeftPressed()) {
                if (nextLeft == 0) nextLeft = now + gap(leftCps.get()); // your own press is the first click
                else if (now >= nextLeft) {
                    Utils.leftClick();
                    mc.options.keyAttack.setDown(true); // leftClick() lets go of the key; you're still holding it
                    nextLeft = now + gap(leftCps.get());
                }
            } else nextLeft = 0;
            if (right.get() && mc.mouseHandler.isRightPressed()) {
                if (nextRight == 0) nextRight = now + gap(rightCps.get());
                else if (now >= nextRight) {
                    Utils.rightClick();
                    nextRight = now + gap(rightCps.get());
                }
            } else nextRight = 0;
        }
    }
}
