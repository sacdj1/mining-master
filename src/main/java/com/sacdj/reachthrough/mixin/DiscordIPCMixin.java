package com.sacdj.reachthrough.mixin;

import com.sacdj.reachthrough.DiscordJoin;
import meteordevelopment.discordipc.DiscordIPC;
import meteordevelopment.discordipc.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Ask to Join: sees Discord's READY / ACTIVITY_JOIN / ACTIVITY_JOIN_REQUEST events. */
@Mixin(value = DiscordIPC.class, remap = false)
public abstract class DiscordIPCMixin {
    @Inject(method = "onPacket", at = @At("HEAD"))
    private static void reachthrough$events(Packet packet, CallbackInfo ci) {
        DiscordJoin.onPacket(packet);
    }
}
