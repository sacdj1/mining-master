package com.sacdj.reachthrough.mixin;

import com.sacdj.reachthrough.modules.AutoJoin;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Auto Join's auto-accept: mark the server's packs as accepted before vanilla decides whether to show the prompt. */
@Mixin(ClientCommonPacketListenerImpl.class)
public abstract class ClientCommonPacketListenerMixin {
    @Shadow @Final protected ServerData serverData;

    @Inject(method = "handleResourcePackPush", at = @At("HEAD"))
    private void reachthrough$autoAcceptPack(ClientboundResourcePackPushPacket packet, CallbackInfo ci) {
        if (serverData != null && AutoJoin.autoAcceptPacks()) {
            if (serverData.getResourcePackStatus() != ServerData.ServerPackStatus.ENABLED) {
                serverData.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
                // The pack downloader was set up at connect time from the old status (Prompt = wait for an answer).
                // No prompt is shown now, so give it the answer, or the pack is queued and never downloaded.
                net.minecraft.client.Minecraft.getInstance().getDownloadedPackSource().allowServerPacks();
            }
        }
    }
}
