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
        long now = System.currentTimeMillis();
        if (mc.gui.screen() != null) {
            lastScreenMs = now;
            chatKeyMs = 0;
            return false;
        }
        // Chat / command key pressed but the game hasn't opened chat yet (it does that on the next tick):
        // letters typed in that gap must not count as key actions.
        if (chatKeyMs != 0 && now - chatKeyMs < 1000) return false;
        return now - lastScreenMs > 350;
    }

    /** When the chat or command key was last pressed with no screen open; 0 once chat has opened. */
    private static volatile long chatKeyMs;

    @EventHandler(priority = meteordevelopment.orbit.EventPriority.HIGHEST)
    private void onKey(meteordevelopment.meteorclient.events.meteor.KeyInputEvent event) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (event.action != meteordevelopment.meteorclient.utils.misc.input.KeyAction.Press || mc.gui.screen() != null || mc.options == null) return;
        if (mc.options.keyChat.matches(event.input) || mc.options.keyCommand.matches(event.input)) chatKeyMs = System.currentTimeMillis();
    }

    @EventHandler
    private void onPostTick(TickEvent.Post event) {
        keysFree(); // records when a screen was last open
        BreakIndicatorsNoEsp.tick();
        GuiColors.install();
        DefaultOn.tick();
        OnlyOnPlot.tick();
        ModuleMarks.tick();
        StarterConfig.tick();
        InventoryTweaksLimits.tick();
        PublicTweaks.tick();
        // Freecam only on the Mining Masters plot: switch it off when you leave.
        var fc = Modules.get().get(meteordevelopment.meteorclient.systems.modules.render.Freecam.class);
        if (fc != null && fc.isActive() && !ServerInfo.onPlot()) {
            fc.toggle();
            meteordevelopment.meteorclient.utils.player.ChatUtils.warning("Freecam turned off: it only works on the Mining Masters plot.");
        }
        Recipes.tick();
        Enchants.tick();
        Enhancements.tick();
        BlockDrops.tick();
        BlockPower.tick();
        Stations.tick();
        SelectionColorSync.tick();
        Backpacks.tick();
        ItemLooks.scanMenu();
        com.sacdj.reachthrough.modules.InventorySnapshot.trackScreens();
        MuseumProgress.tick();
        com.sacdj.reachthrough.commands.KeyConflictsCommand.tick();
        tick++;
        AutoJoin.tick(net.minecraft.client.Minecraft.getInstance());
    }

    /** Block Drops: your own breaks (before the block goes), and blocks near you turning to air (any way of mining). */
    @EventHandler
    private void onBreakBlock(meteordevelopment.meteorclient.events.entity.player.BreakBlockEvent event) {
        var mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.level != null && !event.isCancelled()) BlockDrops.broke(event.blockPos, mc.level.getBlockState(event.blockPos));
    }

    @EventHandler
    private void onPacketSend(meteordevelopment.meteorclient.events.packets.PacketEvent.Send event) {
        BlockPower.onSend(event);
    }

    @EventHandler
    private void onPacketReceive(meteordevelopment.meteorclient.events.packets.PacketEvent.Receive event) {
        BlockPower.onReceive(event);
    }

    @EventHandler
    private void onBlockUpdate(meteordevelopment.meteorclient.events.world.BlockUpdateEvent event) {
        BlockDrops.changed(event.pos, event.oldState, event.newState);
    }

    /** First thing in each frame's 3D render: overlays start a fresh colour list (OverlayColors). */
    @EventHandler(priority = meteordevelopment.orbit.EventPriority.HIGHEST + 100)
    private void onRenderFirst(Render3DEvent event) {
        OverlayColors.frame();
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        keysFree(); // records when a screen was last open
        MineArea ma = Modules.get().get(MineArea.class);
        if (ma != null) ma.drawFromListener(event);
    }

    /** Asteroid keeps W/A/S/D held when a menu opens (its own GUI-move leftover): let go of them unless GUI Move is on. */
    @EventHandler(priority = meteordevelopment.orbit.EventPriority.LOWEST)
    private void onOpenScreen(meteordevelopment.meteorclient.events.game.OpenScreenEvent event) {
        if (!event.isCancelled()) com.sacdj.reachthrough.modules.GuiMove.onOpenScreen(event.screen);
    }

    /** DiamondFire's answer to our own /locate (ServerInfo's plot check): read it and keep it out of chat. */
    @EventHandler(priority = meteordevelopment.orbit.EventPriority.HIGHEST)
    private void onChat(meteordevelopment.meteorclient.events.game.ReceiveMessageEvent event) {
        if (ServerInfo.onChat(event.getMessage().getString())) event.cancel();
    }

    @EventHandler
    private void onGameJoined(GameJoinedEvent event) {
        BreakIndicatorsNoEsp.onWorldChange();
        AutoJoin.onJoined();
    }
}
