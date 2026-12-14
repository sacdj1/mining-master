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
 * Auto Clicker only clicks while you hold the button: hold left / right click and it clicks every N ticks,
 * let go and it stops. Asteroid's own always-clicking modes are removed (their settings are taken out and
 * kept on Disabled).
 */
public final class AutoClickerSpam {
    private static AutoClicker module;
    private static Setting<Boolean> left, right;
    private static Setting<Integer> leftDelay, rightDelay;
    private static int leftTimer, rightTimer;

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
            .description("While you hold left click, click again every spam-delay-left ticks.")
            .defaultValue(true)
            .build());
        leftDelay = g.add(new IntSetting.Builder()
            .name("spam-delay-left")
            .description("Ticks between left clicks while held (1 = 20 clicks a second).")
            .defaultValue(2)
            .range(1, 100)
            .sliderRange(1, 20)
            .visible(() -> left.get())
            .build());
        right = g.add(new BoolSetting.Builder()
            .name("hold-to-spam-right")
            .description("While you hold right click, click again every spam-delay-right ticks.")
            .defaultValue(true)
            .build());
        rightDelay = g.add(new IntSetting.Builder()
            .name("spam-delay-right")
            .description("Ticks between right clicks while held (1 = 20 clicks a second).")
            .defaultValue(2)
            .range(1, 100)
            .sliderRange(1, 20)
            .visible(() -> right.get())
            .build());
        MeteorClient.EVENT_BUS.subscribe(new Listener());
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
            if (!module.isActive() || mc.player == null) { leftTimer = rightTimer = 0; return; }
            Setting<?> inScreens = module.settings.get("while-in-screens");
            if (mc.gui.screen() != null && !(inScreens != null && Boolean.TRUE.equals(inScreens.get()))) { leftTimer = rightTimer = 0; return; }
            if (left.get() && mc.mouseHandler.isLeftPressed()) {
                if (++leftTimer >= leftDelay.get()) { leftTimer = 0; Utils.leftClick(); }
            } else leftTimer = 0;
            if (right.get() && mc.mouseHandler.isRightPressed()) {
                if (++rightTimer >= rightDelay.get()) { rightTimer = 0; Utils.rightClick(); }
            } else rightTimer = 0;
        }
    }
}
