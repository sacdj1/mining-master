package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.ReachThroughAddon;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.StringSetting;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import meteordevelopment.orbit.EventHandler;

/** Small helpers. Avoid suffocation: runs a command (e.g. a teleport to the surface) when your head is stuck in a block. */
public class Extras extends Module {
    private final SettingGroup sgSuffocation = settings.createGroup("Avoid Suffocation");

    private final Setting<Boolean> avoidSuffocation = sgSuffocation.add(new BoolSetting.Builder()
        .name("avoid-suffocation")
        .description("When your head is stuck inside a block, send the command below to get out.")
        .defaultValue(true)
        .build()
    );

    private final Setting<String> command = sgSuffocation.add(new StringSetting.Builder()
        .name("command")
        .description("Sent exactly as you type it. Put the / yourself for commands (/spawn, /top). Without a / it goes as a normal chat message, for servers with their own command style (e.g. @spawn).")
        .defaultValue("/spawn")
        .visible(avoidSuffocation::get)
        .build()
    );

    private final Setting<Integer> stuckTicks = sgSuffocation.add(new IntSetting.Builder()
        .name("stuck-ticks")
        .description("How long your head must be inside a block before the command is sent (20 = 1 second).")
        .defaultValue(5)
        .range(1, 100)
        .sliderRange(1, 40)
        .visible(avoidSuffocation::get)
        .build()
    );

    private final Setting<Integer> cooldown = sgSuffocation.add(new IntSetting.Builder()
        .name("cooldown")
        .description("Ticks to wait after sending before it can send again.")
        .defaultValue(60)
        .range(10, 1200)
        .sliderRange(20, 200)
        .visible(avoidSuffocation::get)
        .build()
    );

    private int stuck;
    private int cooldownLeft;

    public Extras() {
        super(ReachThroughAddon.CATEGORY, "extras", "Small helpers: avoid suffocation (runs a teleport command when you're stuck in a block).");
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.player == null || mc.getConnection() == null) return;
        if (cooldownLeft > 0) cooldownLeft--;
        if (!avoidSuffocation.get() || mc.player.isSpectator() || mc.player.isCreative()) {
            stuck = 0;
            return;
        }
        stuck = mc.player.isInWall() ? stuck + 1 : 0;
        if (stuck < stuckTicks.get() || cooldownLeft > 0) return;
        String cmd = command.get().trim();
        if (cmd.isEmpty()) return;
        // Sent exactly as typed: "/spawn" goes as a command, "@spawn" (or anything else) as a normal chat message.
        ChatUtils.sendPlayerMsg(cmd);
        info("Stuck in a block - sent %s", cmd);
        stuck = 0;
        cooldownLeft = cooldown.get();
    }
}
