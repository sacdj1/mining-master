package com.sacdj.reachthrough.mixin;

import meteordevelopment.discordipc.DiscordIPC;
import meteordevelopment.discordipc.connection.Connection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The library's open connection, so Mining Master can SUBSCRIBE to Discord's join events. */
@Mixin(value = DiscordIPC.class, remap = false)
public interface DiscordIPCAccessor {
    @Accessor("c")
    static Connection reachthrough$connection() {
        throw new AssertionError();
    }
}
