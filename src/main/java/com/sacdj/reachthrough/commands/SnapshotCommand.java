package com.sacdj.reachthrough.commands;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.sacdj.reachthrough.modules.InventorySnapshot;
import meteordevelopment.meteorclient.commands.Command;
import meteordevelopment.meteorclient.systems.modules.Modules;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;

/** .snapshot = every item in the open screen / your inventory;  .snapshot hovered = the hovered/held item. */
public class SnapshotCommand extends Command {
    public SnapshotCommand() {
        super("snapshot", "Save every item (with all its data) in your inventory or the open menu to a file. .snapshot hovered = only the held item.");
    }

    @Override
    public void build(LiteralArgumentBuilder<ClientSuggestionProvider> builder) {
        builder.executes(ctx -> {
            if (!com.sacdj.reachthrough.Locks.devUnlocked()) { meteordevelopment.meteorclient.utils.player.ChatUtils.error("Unlock with .dev first."); return SINGLE_SUCCESS; }
            Modules.get().get(InventorySnapshot.class).snapshotAll();
            return SINGLE_SUCCESS;
        });
        builder.then(literal("hovered").executes(ctx -> {
            if (!com.sacdj.reachthrough.Locks.devUnlocked()) { meteordevelopment.meteorclient.utils.player.ChatUtils.error("Unlock with .dev first."); return SINGLE_SUCCESS; }
            Modules.get().get(InventorySnapshot.class).snapshotHovered();
            return SINGLE_SUCCESS;
        }));
    }
}
