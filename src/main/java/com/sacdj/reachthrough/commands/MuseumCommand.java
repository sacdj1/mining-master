package com.sacdj.reachthrough.commands;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.sacdj.reachthrough.modules.ItemInfo;
import meteordevelopment.meteorclient.commands.Command;
import meteordevelopment.meteorclient.systems.modules.Modules;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;

/** .museum = how many items the museum index knows here; .museum clear = forget them. */
public class MuseumCommand extends Command {
    public MuseumCommand() {
        super("museum", "Item Info's museum index: .museum shows the counts, .museum clear forgets this server's index.");
    }

    @Override
    public void build(LiteralArgumentBuilder<ClientSuggestionProvider> builder) {
        builder.executes(ctx -> {
            int[] c = Modules.get().get(ItemInfo.class).museumCounts();
            if (c[0] + c[1] == 0) info("Museum index is empty. Open the museum's collections and flip through every page of each.");
            else info("Museum index: %d in the museum, %d not yet (%d total).", c[0], c[1], c[0] + c[1]);
            return SINGLE_SUCCESS;
        });
        builder.then(literal("clear").executes(ctx -> {
            Modules.get().get(ItemInfo.class).museumClear();
            info("Museum index cleared for this server.");
            return SINGLE_SUCCESS;
        }));
    }
}
