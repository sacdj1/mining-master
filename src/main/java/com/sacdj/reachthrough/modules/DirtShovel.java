package com.sacdj.reachthrough.modules;

import net.minecraft.world.level.block.Blocks;

/** While you hold the Dirt Shovel, only dirt can be mined with it. */
public class DirtShovel extends ShovelGuard {
    public DirtShovel() {
        super("dirt-shovel", "Dirt Shovel", "dirt", Blocks.DIRT, Blocks.COARSE_DIRT, Blocks.ROOTED_DIRT, Blocks.GRASS_BLOCK,
            Blocks.PODZOL, Blocks.MYCELIUM, Blocks.DIRT_PATH, Blocks.FARMLAND, Blocks.MUD);
    }
}
