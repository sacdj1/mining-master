package com.sacdj.reachthrough.modules;

import net.minecraft.world.level.block.Blocks;

/** While you hold the Snow Shovel, only snow can be mined with it. */
public class SnowShovel extends ShovelGuard {
    public SnowShovel() {
        super("snow-shovel", "Snow Shovel", "snow", Blocks.SNOW, Blocks.SNOW_BLOCK, Blocks.POWDER_SNOW);
    }
}
