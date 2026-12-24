package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.ReachThroughAddon;
import meteordevelopment.meteorclient.events.entity.player.StartBreakingBlockEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Break Guard: one block per click. Holding attack breaks the block you're on, then nothing more until you let go
 * and press again, so holding the button never runs on into the blocks behind it.
 */
@Works(Works.Where.Anywhere)
@PlotSwitch(PlotSwitch.Mode.On)
public class BreakGuard extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    public enum ListMode { Whitelist, Blacklist }

    private final Setting<ListMode> listMode = sgGeneral.add(new meteordevelopment.meteorclient.settings.EnumSetting.Builder<ListMode>()
        .name("list-mode")
        .description("Whitelist = Break Guard ignores the listed blocks (they never count and can always be broken). Blacklist = it only applies to the listed blocks.")
        .defaultValue(ListMode.Whitelist)
        .build());

    private final Setting<java.util.List<net.minecraft.world.level.block.Block>> list = sgGeneral.add(new meteordevelopment.meteorclient.settings.BlockListSetting.Builder()
        .name("blocks")
        .description("Whitelist: blocks Break Guard ignores. Blacklist: the only blocks it applies to.")
        .defaultValue(new java.util.ArrayList<>())
        .build());

    private final Setting<Boolean> noSwing = sgGeneral.add(new BoolSetting.Builder()
        .name("no-swing-after-break")
        .description("After the block breaks, holding attack does nothing at all (no arm swing), instead of just not breaking.")
        .defaultValue(true)
        .build());

    /** The block this press is breaking, and what it was when we started on it. */
    private BlockPos target;
    private BlockState targetState;
    /** This press has broken its block: nothing more until attack is released. */
    private boolean done;

    public BreakGuard() {
        super(ReachThroughAddon.CATEGORY, "break-guard", "One block per click: holding attack breaks a single block, then stops until you let go.");
    }

    @Override
    public void onDeactivate() {
        target = null;
        done = false;
    }

    private static BreakGuard instance() {
        Modules m = Modules.get();
        BreakGuard g = m == null ? null : m.get(BreakGuard.class);
        return g != null && g.isActive() ? g : null;
    }

    /** A block Break Guard leaves alone: breaking it doesn't count, and it can always be broken. */
    private boolean ignored(net.minecraft.world.level.block.Block b) {
        return listMode.get() == ListMode.Whitelist ? list.get().contains(b) : !list.get().contains(b);
    }

    private boolean attackHeld() {
        return mc.options != null && mc.options.keyAttack.isDown();
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.level == null || !attackHeld()) {
            target = null;
            done = false;
            return;
        }
        if (done) return;
        // The block we were breaking is gone (or turned into something else): that was this press's one block.
        if (target != null && mc.level.getBlockState(target).getBlock() != targetState.getBlock()) {
            if (!ignored(targetState.getBlock())) {
                done = true; // an ignored block doesn't use up this press
                return;
            }
            target = null;
        }
        // Otherwise follow the block under the crosshair: that's the one this press is breaking.
        if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            if (!hit.getBlockPos().equals(target)) {
                target = hit.getBlockPos().immutable();
                targetState = mc.level.getBlockState(target);
            }
        } else target = null;
    }

    /** For the Guards HUD: this press already broke its block and you're still holding attack. */
    public boolean waitingForRelease() { return done && attackHeld(); }

    // ---- queries used by other code (same shape as the other guards)

    /** True if Break Guard is on, attack is held and this press already broke its block. */
    public static boolean blocksBreaking(BlockPos pos) {
        BreakGuard g = instance();
        return g != null && pos != null && g.done && g.attackHeld() && g.mc.level != null && !g.ignored(g.mc.level.getBlockState(pos).getBlock());
    }

    /** True if a left-click on this block should be swallowed entirely (no swing). */
    public static boolean blocksLeftClick(BlockPos pos) {
        BreakGuard g = instance();
        return g != null && g.noSwing.get() && blocksBreaking(pos);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    private void onStartBreaking(StartBreakingBlockEvent event) {
        if (blocksBreaking(event.blockPos)) event.cancel();
    }
}
