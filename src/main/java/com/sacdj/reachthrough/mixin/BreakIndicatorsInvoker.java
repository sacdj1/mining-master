package com.sacdj.reachthrough.mixin;

import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.systems.modules.render.BreakIndicators;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Lets the "on-top" path call Break Indicators' drawing from a later (lowest-priority) render listener. */
@Mixin(value = BreakIndicators.class, remap = false)
public interface BreakIndicatorsInvoker {
    @Invoker("renderNormal")
    void reachthrough$renderNormal(Render3DEvent event);

    @Invoker("renderBlock")
    void reachthrough$renderBlock(Render3DEvent event, net.minecraft.world.phys.AABB box, net.minecraft.core.BlockPos pos, double shrink, double progress);
}
