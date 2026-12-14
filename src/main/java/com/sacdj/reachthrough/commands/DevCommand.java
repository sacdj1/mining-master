package com.sacdj.reachthrough.commands;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.sacdj.reachthrough.Locks;
import meteordevelopment.meteorclient.commands.Command;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;

/** .dev shows/hides the Mining Master Dev category. Hiding it turns off anything in it that's running. */
public class DevCommand extends Command {
    public DevCommand() {
        super("dev", "Shows or hides the developer modules.");
    }

    @Override
    public void build(LiteralArgumentBuilder<ClientSuggestionProvider> builder) {
        builder.executes(ctx -> {
            boolean on = Locks.toggleDev();
            ChatUtils.info(on ? "Dev modules are now visible." : "Dev modules are now hidden.");
            return SINGLE_SUCCESS;
        });
    }
}
