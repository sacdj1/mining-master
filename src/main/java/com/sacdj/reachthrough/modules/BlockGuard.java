package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.Notices;
import com.sacdj.reachthrough.ReachThroughAddon;
import meteordevelopment.meteorclient.events.entity.player.StartBreakingBlockEvent;
import meteordevelopment.meteorclient.settings.BlockListSetting;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.KeybindSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.ArrayList;
import java.util.List;

/**
 * Block Guard: you can only break the blocks in its list. Every other block can't be broken, and by default a
 * left-click on one does nothing at all (no arm swing); right-clicks can be stopped too.
 */
@Works(Works.Where.Anywhere)
@PlotSwitch(PlotSwitch.Mode.On)
public class BlockGuard extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<List<Block>> allowed = sgGeneral.add(new BlockListSetting.Builder()
        .name("breakable-blocks")
        .description("The only blocks you can break. Empty list = Block Guard does nothing.")
        .defaultValue(new ArrayList<>())
        .build());

    private final Setting<Keybind> addKey = sgGeneral.add(new KeybindSetting.Builder()
        .name("add-remove-key")
        .description("Adds the block you're looking at to the list, or removes it if it's already there.")
        .defaultValue(Keybind.none())
        .action(this::toggleAimed)
        .build());

    private final Setting<Keybind> bypassKey = sgGeneral.add(new KeybindSetting.Builder()
        .name("bypass-key")
        .description("Hold to break any block for as long as the key is held.")
        .defaultValue(Keybind.none())
        .build());

    private final Setting<Boolean> noSwing = sgGeneral.add(new BoolSetting.Builder()
        .name("no-swing-on-other-blocks")
        .description("Left-clicking a block that isn't in the list does nothing at all (no arm swing), instead of just not breaking it.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> noInteract = sgGeneral.add(new BoolSetting.Builder()
        .name("no-right-click-on-other-blocks")
        .description("Also stop right-clicking blocks that aren't in the list (chests, doors, buttons... too).")
        .defaultValue(false)
        .build());

    public BlockGuard() {
        super(ReachThroughAddon.CATEGORY, "block-guard", "Only lets you break the blocks in a list; every other block can't be broken (or even clicked).");
    }

    private static BlockGuard instance() {
        Modules m = Modules.get();
        BlockGuard g = m == null ? null : m.get(BlockGuard.class);
        return g != null && g.isActive() ? g : null;
    }

    private void toggleAimed() {
        if (mc.player == null || mc.level == null || !com.sacdj.reachthrough.ActivationWatchdog.keysFree()) return;
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
            Notices.warn(this, "Look at a block first.");
            return;
        }
        Block b = mc.level.getBlockState(hit.getBlockPos()).getBlock();
        List<Block> list = new ArrayList<>(allowed.get());
        boolean add = !list.remove(b);
        if (add) list.add(b);
        allowed.set(list);
        Notices.overlay(this, b.getName().getString() + (add ? " can be broken" : " removed from the list"));
    }

    /** A copy of the breakable-blocks list (for .guard). */
    public List<Block> blocks() {
        return new ArrayList<>(allowed.get());
    }

    public void setBlocks(List<Block> blocks) {
        allowed.set(new ArrayList<>(blocks));
    }

    /** For the Guards HUD: how many breakable blocks are listed, and whether the bypass key is held. */
    public int listSize() { return allowed.get().size(); }

    public boolean bypassing() { return com.sacdj.reachthrough.ActivationWatchdog.keysFree() && bypassKey.get().isPressed(); }

    // ---- queries used by other code (same shape as Layer / Line Guard)

    /** True if Block Guard is on and this block isn't in the list. */
    public static boolean blocksBreaking(BlockPos pos) {
        BlockGuard g = instance();
        if (g == null || g.mc.level == null || g.allowed.get().isEmpty()) return false;
        if (com.sacdj.reachthrough.ActivationWatchdog.keysFree() && g.bypassKey.get().isPressed()) return false;
        return !g.allowed.get().contains(g.mc.level.getBlockState(pos).getBlock());
    }

    /** True if a left-click on this block should be swallowed entirely (no swing). */
    public static boolean blocksLeftClick(BlockPos pos) {
        BlockGuard g = instance();
        return g != null && g.noSwing.get() && blocksBreaking(pos);
    }

    /** True if right-clicking this block should be stopped. */
    public static boolean blocksInteract(BlockPos pos) {
        BlockGuard g = instance();
        return g != null && g.noInteract.get() && blocksBreaking(pos);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    private void onStartBreaking(StartBreakingBlockEvent event) {
        if (blocksBreaking(event.blockPos)) event.cancel();
    }
}
