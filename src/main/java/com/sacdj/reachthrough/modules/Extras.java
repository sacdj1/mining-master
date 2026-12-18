package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.Notices;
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

/**
 * Small helpers. Avoid suffocation: runs a command (e.g. a teleport to the surface) when your head is stuck in a block.
 * Lava escape: runs a command (default @s) when you fall in lava.
 */
@Works(Works.Where.DiamondFire)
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

    private final SettingGroup sgLava = settings.createGroup("Lava Escape");

    private final Setting<Boolean> lavaEscape = sgLava.add(new BoolSetting.Builder()
        .name("lava-escape")
        .description("When you fall in lava, send the command below to get out.")
        .defaultValue(true)
        .build()
    );

    private final Setting<String> lavaCommand = sgLava.add(new StringSetting.Builder()
        .name("lava-command")
        .description("Sent exactly as you type it: with a / as a command, without (like @s) as a chat message.")
        .defaultValue("@s")
        .visible(lavaEscape::get)
        .build()
    );

    private final Setting<Integer> lavaTicks = sgLava.add(new IntSetting.Builder()
        .name("lava-ticks")
        .description("How long you must be in lava before the command is sent (1 = straight away, 20 = 1 second).")
        .defaultValue(1)
        .range(1, 100)
        .sliderRange(1, 40)
        .visible(lavaEscape::get)
        .build()
    );

    private final Setting<Integer> lavaCooldown = sgLava.add(new IntSetting.Builder()
        .name("lava-cooldown")
        .description("Ticks to wait after sending before it can send again.")
        .defaultValue(60)
        .range(10, 1200)
        .sliderRange(20, 200)
        .visible(lavaEscape::get)
        .build()
    );

    private int stuck;
    private int cooldownLeft;
    private int inLava;
    private int lavaCooldownLeft;

    public Extras() {
        super(ReachThroughAddon.CATEGORY, "extras", "Small helpers: avoid suffocation and lava escape (run a command when you're stuck in a block or fall in lava).");
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.player == null || mc.getConnection() == null) return;
        if (cooldownLeft > 0) cooldownLeft--;
        lavaTick();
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
        Notices.info(this, "Stuck in a block - sent %s", cmd);
        stuck = 0;
        cooldownLeft = cooldown.get();
    }

    private void lavaTick() {
        if (lavaCooldownLeft > 0) lavaCooldownLeft--;
        if (!lavaEscape.get() || mc.player.isSpectator() || mc.player.isCreative() || !mc.player.isAlive()) {
            inLava = 0;
            return;
        }
        inLava = mc.player.isInLava() ? inLava + 1 : 0;
        if (inLava < lavaTicks.get() || lavaCooldownLeft > 0) return;
        String cmd = lavaCommand.get().trim();
        if (cmd.isEmpty()) return;
        ChatUtils.sendPlayerMsg(cmd);
        Notices.info(this, "In lava - sent %s", cmd);
        inLava = 0;
        lavaCooldownLeft = lavaCooldown.get();
    }
}
