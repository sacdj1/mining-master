package com.sacdj.reachthrough.mixin;

import com.sacdj.reachthrough.ServerInfo;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundTabListPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tab list text (for the Discord status), DiamondFire's break bar and block-break packets (for Break Indicators). */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {
    @Inject(method = "handleTabListCustomisation", at = @At("HEAD"))
    private void reachthrough$tabList(ClientboundTabListPacket packet, CallbackInfo ci) {
        ServerInfo.tabHeader = packet.header().getString();
        ServerInfo.tabFooter = packet.footer().getString();
        ServerInfo.tabHeaderText = packet.header();
        ServerInfo.tabFooterText = packet.footer();
    }

    @Inject(method = "setActionBarText", at = @At("HEAD"))
    private void reachthrough$actionBar(ClientboundSetActionBarTextPacket p, CallbackInfo ci) {
        com.sacdj.reachthrough.DfBreakBar.onActionBar(p.text());
        com.sacdj.reachthrough.modules.Alerts.onActionBar(p.text());
        com.sacdj.reachthrough.BlockDrops.onActionBar(p.text());
    }

    @Inject(method = "setTitleText", at = @At("HEAD"))
    private void reachthrough$title(ClientboundSetTitleTextPacket p, CallbackInfo ci) {
        com.sacdj.reachthrough.modules.Alerts.onTitle(p.text());
    }

    @Inject(method = "setSubtitleText", at = @At("HEAD"))
    private void reachthrough$subtitle(ClientboundSetSubtitleTextPacket p, CallbackInfo ci) {
        com.sacdj.reachthrough.modules.Alerts.onSubtitle(p.text());
    }

    @Inject(method = "handleBlockDestruction", at = @At("HEAD"))
    private void reachthrough$blockBreak(ClientboundBlockDestructionPacket p, CallbackInfo ci) {
        com.sacdj.reachthrough.BreakIndicatorsNoEsp.onPacket(p.getId(), p.getPos());
    }
}
