package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.Notices;
import com.sacdj.reachthrough.ReachThroughAddon;
import meteordevelopment.meteorclient.settings.BlockListSetting;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.StringSetting;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.Locale;

/**
 * While you hold a certain tool (by name), only its blocks can be mined: clicks on anything else are stopped, and
 * other modules that mine for you skip them too. Optionally the other way round as well: its blocks can only be
 * broken with it. A bypass key lifts both. {@link SnowShovel} and {@link DirtShovel}.
 */
@Works(Works.Where.MiningMasters)
public abstract class ShovelGuard extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<String> toolName;
    private final Setting<List<Block>> blocks;
    private final Setting<Boolean> onlyThisTool;

    private final Setting<Boolean> warn = sgGeneral.add(new BoolSetting.Builder()
        .name("warn")
        .description("Say in chat (at most every few seconds) when a block is stopped.")
        .defaultValue(true)
        .build());

    private final Setting<meteordevelopment.meteorclient.utils.misc.Keybind> bypassKey = sgGeneral.add(new meteordevelopment.meteorclient.settings.KeybindSetting.Builder()
        .name("bypass-key")
        .description("Hold to break anything with anything for as long as the key is held.")
        .defaultValue(meteordevelopment.meteorclient.utils.misc.Keybind.none())
        .build());

    private long lastWarn;

    protected ShovelGuard(String name, String tool, String what, Block... defaults) {
        super(ReachThroughAddon.CATEGORY, name, "While you hold the " + tool + ", only " + what + " can be mined with it.");
        toolName = sgGeneral.add(new StringSetting.Builder()
            .name("tool-name")
            .description("The held item counts when its name contains this (case ignored).")
            .defaultValue(tool)
            .build());
        blocks = sgGeneral.add(new BlockListSetting.Builder()
            .name("blocks")
            .description("The blocks the " + tool + " may mine.")
            .defaultValue(defaults)
            .build());
        onlyThisTool = sgGeneral.add(new BoolSetting.Builder()
            .name("only-" + tool.toLowerCase(Locale.ROOT).replace(' ', '-') + "-breaks-them")
            .description("The other way round too: these blocks can't be broken with any other tool (or your hand), only with the " + tool + ".")
            .defaultValue(true)
            .build());
    }

    /** This item is this guard's tool (by tool-name). */
    public boolean isTool(ItemStack st) {
        String want = toolName.get().strip().toLowerCase(Locale.ROOT);
        return st != null && !st.isEmpty() && !want.isEmpty() && st.getHoverName().getString().toLowerCase(Locale.ROOT).contains(want);
    }

    /** The block is one of this tool's blocks (its list, whether the guard is on or not). */
    public boolean ownsBlock(Block b) {
        return blocks.get().contains(b);
    }

    /** On, with only-<tool>-breaks-them: its blocks can't be broken with anything else. */
    public boolean requiresTool() {
        return isActive() && onlyThisTool.get();
    }

    /** On: the tool can't mine other blocks. */
    public boolean restrictsTool() {
        return isActive();
    }

    private boolean holdingTool() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return false;
        ItemStack held = mc.player.getMainHandItem();
        String want = toolName.get().strip().toLowerCase(Locale.ROOT);
        return !held.isEmpty() && !want.isEmpty() && held.getHoverName().getString().toLowerCase(Locale.ROOT).contains(want);
    }

    boolean stops(BlockPos pos, boolean say) {
        if (!isActive()) return false;
        if (bypassKey.get().isSet() && bypassKey.get().isPressed() && com.sacdj.reachthrough.ActivationWatchdog.keysFree()) return false;
        BlockState st = Minecraft.getInstance().level.getBlockState(pos);
        if (!holdingTool()) {
            // not holding it: its blocks are off limits (only-<tool>-breaks-them)
            if (!onlyThisTool.get() || st.isAir() || !blocks.get().contains(st.getBlock())) return false;
            long now = System.currentTimeMillis();
            if (say && warn.get() && now - lastWarn > 3000) {
                lastWarn = now;
                Notices.warn(this, "%s can only be broken with the %s.", st.getBlock().getName().getString(), toolName.get());
            }
            return true;
        }
        if (st.isAir() || blocks.get().contains(st.getBlock())) return false;
        long now = System.currentTimeMillis();
        if (say && warn.get() && now - lastWarn > 3000) {
            lastWarn = now;
            Notices.warn(this, "The %s only mines its own blocks: not %s.", toolName.get(), st.getBlock().getName().getString());
        }
        return true;
    }

    /** True if Snow Shovel or Dirt Shovel stops breaking this block with what you're holding now. */
    public static boolean blocks(BlockPos pos, boolean warn) {
        Modules m = Modules.get();
        if (m == null || Minecraft.getInstance().level == null) return false;
        if (com.sacdj.reachthrough.BreakHooks.ready(pos)) return false; // the right tool will be in hand before the break
        SnowShovel s = m.get(SnowShovel.class);
        DirtShovel d = m.get(DirtShovel.class);
        return (s != null && s.stops(pos, warn)) | (d != null && d.stops(pos, warn));
    }
}
