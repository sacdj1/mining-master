package com.sacdj.reachthrough;

import net.minecraft.core.BlockPos;

import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Hooks around breaking a block, for modules that need to act first. Empty unless a module fills them in.
 * beforeBreak: called just before a block is hit or mined (by hand or by a mining module).
 * toolReady: true = something will get the right tool in hand before the break, so tool rules needn't refuse it.
 */
public final class BreakHooks {
    private BreakHooks() {}

    public static volatile Consumer<BlockPos> beforeBreak = pos -> {};
    public static volatile Predicate<BlockPos> toolReady = pos -> false;

    public static void before(BlockPos pos) {
        if (pos != null) beforeBreak.accept(pos);
    }

    public static boolean ready(BlockPos pos) {
        return pos != null && toolReady.test(pos);
    }
}
