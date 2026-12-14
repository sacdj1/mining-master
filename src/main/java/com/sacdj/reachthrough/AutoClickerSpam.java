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
 * Adds "hold to spam" to Asteroid's Auto Clicker: while you physically hold left / right click, it clicks
 * every N ticks. Let go and it stops. Turning one on sets that side's own mode to Disabled so they don't fight.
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
        SettingGroup g = ac.settings.createGroup("Hold To Spam");
        left = g.add(new BoolSetting.Builder()
            .name("hold-to-spam-left")
            .description("While you hold left click, click again every spam-delay-left ticks. Sets mode-left to Disabled.")
            .defaultValue(false)
            .onChanged(v -> { if (v) disableMode("mode-left"); })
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
            .description("While you hold right click, click again every spam-delay-right ticks. Sets mode-right to Disabled.")
            .defaultValue(false)
            .onChanged(v -> { if (v) disableMode("mode-right"); })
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

    @SuppressWarnings("unchecked")
    private static void disableMode(String name) {
        Setting<?> s = module.settings.get(name);
        if (s != null && s.get() instanceof AutoClicker.Mode) ((Setting<AutoClicker.Mode>) s).set(AutoClicker.Mode.Disabled);
    }

    public static final class Listener {
        @EventHandler
        private void onTick(TickEvent.Post e) {
            Minecraft mc = Minecraft.getInstance();
            if (module == null || !module.isActive() || mc.player == null) { leftTimer = rightTimer = 0; return; }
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
