package com.sacdj.reachthrough.mixin;

import com.sacdj.reachthrough.BreakIndicatorsNoEsp;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import meteordevelopment.meteorclient.systems.modules.render.BreakIndicators;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.server.level.BlockDestructionProgress;
import org.spongepowered.asm.mixin.Mixin;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.SortedSet;

/** no-esp: the level's destruction list is filtered to your own entries (your id, or blocks you're hitting). */
@Mixin(value = BreakIndicators.class, remap = false)
public abstract class AsteroidBreakIndicatorsMixin {
    /** on-top: skip the normal-priority draw; BreakIndicatorsNoEsp draws it last instead, over every other box. */
    @Inject(method = "onRender", at = @At("HEAD"), cancellable = true)
    private void reachthrough$drawLater(Render3DEvent event, CallbackInfo ci) {
        if (BreakIndicatorsNoEsp.onTop() && !BreakIndicatorsNoEsp.drawingLate) ci.cancel();
    }

    @Redirect(method = "renderNormal", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;destructionProgress()Lit/unimi/dsi/fastutil/longs/Long2ObjectMap;"))
    private Long2ObjectMap<SortedSet<BlockDestructionProgress>> reachthrough$ownOnly(ClientLevel level) {
        return BreakIndicatorsNoEsp.on() ? BreakIndicatorsNoEsp.ownOnly(level.destructionProgress()) : level.destructionProgress();
    }

    @Inject(method = "renderNormal", at = @At("HEAD"))
    private void reachthrough$dfBegin(Render3DEvent event, CallbackInfo ci) {
        BreakIndicatorsNoEsp.beginRender();
    }

    @Inject(method = "renderNormal", at = @At("RETURN"))
    private void reachthrough$dfEnd(Render3DEvent event, CallbackInfo ci) {
        BreakIndicatorsNoEsp.endRender((BreakIndicators) (Object) this, event);
    }

    /** OverlayColors: the break overlay's colours shift when another overlay already drew a similar colour on that block. */
    @org.spongepowered.asm.mixin.injection.ModifyArg(method = "renderBlock", at = @At(value = "INVOKE", target = "Lmeteordevelopment/meteorclient/renderer/Renderer3D;box(DDDDDDLmeteordevelopment/meteorclient/utils/render/color/Color;Lmeteordevelopment/meteorclient/utils/render/color/Color;Lmeteordevelopment/meteorclient/renderer/ShapeMode;I)V"), index = 6)
    private meteordevelopment.meteorclient.utils.render.color.Color reachthrough$sideApart(meteordevelopment.meteorclient.utils.render.color.Color c) {
        return com.sacdj.reachthrough.OverlayColors.adjust(BreakIndicatorsNoEsp.drawingPos, "break-indicators", com.sacdj.reachthrough.BreakColors.apply(c, true));
    }

    @org.spongepowered.asm.mixin.injection.ModifyArg(method = "renderBlock", at = @At(value = "INVOKE", target = "Lmeteordevelopment/meteorclient/renderer/Renderer3D;box(DDDDDDLmeteordevelopment/meteorclient/utils/render/color/Color;Lmeteordevelopment/meteorclient/utils/render/color/Color;Lmeteordevelopment/meteorclient/renderer/ShapeMode;I)V"), index = 7)
    private meteordevelopment.meteorclient.utils.render.color.Color reachthrough$lineApart(meteordevelopment.meteorclient.utils.render.color.Color c) {
        return com.sacdj.reachthrough.OverlayColors.adjust(BreakIndicatorsNoEsp.drawingPos, "break-indicators", com.sacdj.reachthrough.BreakColors.apply(c, false));
    }

    /** progress-source DiamondFireBar: the block you are mining is drawn with DiamondFire's bar progress. */
    @Redirect(method = "renderNormal", at = @At(value = "INVOKE", target = "Lmeteordevelopment/meteorclient/systems/modules/render/BreakIndicators;renderBlock(Lmeteordevelopment/meteorclient/events/render/Render3DEvent;Lnet/minecraft/world/phys/AABB;Lnet/minecraft/core/BlockPos;DD)V"))
    private void reachthrough$dfProgress(BreakIndicators self, Render3DEvent event, net.minecraft.world.phys.AABB box, net.minecraft.core.BlockPos pos, double shrink, double progress) {
        BreakIndicatorsNoEsp.renderBlock(self, event, box, pos, shrink, progress);
    }
}
