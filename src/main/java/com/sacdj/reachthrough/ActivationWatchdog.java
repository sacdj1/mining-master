package com.sacdj.reachthrough;

import com.sacdj.reachthrough.modules.AutoJoin;
import com.sacdj.reachthrough.modules.MineArea;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.events.game.GameJoinedEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.orbit.EventHandler;

/**
 * Per-tick housekeeping shared by the modules: remembers when a screen was last open (so key actions
 * don't fire while typing), runs AutoJoin, and keeps modules that start before the server has sent
 * your permissions running once they're allowed.
 */
public class ActivationWatchdog {
    public static long tick;

    /** Last time (ms) a screen such as chat was open. */
    public static volatile long lastScreenMs;

    /**
     * True when keys belong to the game: no screen open now or in the last 350 ms. Asteroid/Meteor fire key
     * actions on key RELEASE, so a letter typed just before Enter would otherwise trigger after chat closes.
     */
    public static boolean keysFree() {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.gui.screen() != null) {
            lastScreenMs = System.currentTimeMillis();
            return false;
        }
        return System.currentTimeMillis() - lastScreenMs > 350;
    }

    @EventHandler
    private void onPostTick(TickEvent.Post event) {
        keysFree(); // records when a screen was last open
        BreakIndicatorsNoEsp.tick();
        GuiColors.install();
        DefaultOn.tick();
        InventoryTweaksLimits.tick();
        PublicTweaks.tick();
        // Freecam only on the Mining Masters plot: switch it off when you leave.
        var fc = Modules.get().get(meteordevelopment.meteorclient.systems.modules.render.Freecam.class);
        if (fc != null && fc.isActive() && !ServerInfo.onPlot()) {
            fc.toggle();
            meteordevelopment.meteorclient.utils.player.ChatUtils.warning("Freecam turned off: it only works on the Mining Masters plot.");
        }
        Recipes.tick();
        MuseumProgress.tick();
        com.sacdj.reachthrough.commands.KeyConflictsCommand.tick();
        tick++;
        AutoJoin.tick(net.minecraft.client.Minecraft.getInstance());
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        keysFree(); // records when a screen was last open
        MineArea ma = Modules.get().get(MineArea.class);
        if (ma != null) ma.drawFromListener(event);
    }

    @EventHandler
    private void onGameJoined(GameJoinedEvent event) {
        BreakIndicatorsNoEsp.onWorldChange();
        AutoJoin.onJoined();
    }
}
