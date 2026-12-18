package com.sacdj.reachthrough.commands;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.sacdj.reachthrough.modules.HornPlayer;
import meteordevelopment.meteorclient.commands.Command;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;

import java.util.List;

/** .horn = the songs in mining-master/songs/ and the angle line;  .horn play <file>;  .horn stop. */
public class HornCommand extends Command {
    public HornCommand() {
        super("horn", "Goat Horn Player: list songs, .horn play <file>, .horn stop, .horn folder (open the songs folder), .horn band add/remove <name> (play together).");
    }

    private static HornPlayer module() { return Modules.get().get(HornPlayer.class); }

    @Override
    public void build(LiteralArgumentBuilder<ClientSuggestionProvider> builder) {
        builder.executes(ctx -> {
            List<String> files = HornPlayer.songFiles();
            if (files.isEmpty()) ChatUtils.info("No songs yet: put .nbs (Note Block Studio) or .txt files in .minecraft/mining-master/songs/.");
            else ChatUtils.info("Songs in mining-master/songs/: %s", String.join(", ", files));
            ChatUtils.info("%s", module().lineInfo());
            return SINGLE_SUCCESS;
        });
        builder.then(literal("play").then(argument("file", StringArgumentType.greedyString())
            .suggests((ctx, b) -> {
                for (String f : HornPlayer.songFiles()) b.suggest(f);
                return b.buildFuture();
            })
            .executes(ctx -> {
                module().playFile(StringArgumentType.getString(ctx, "file"));
                return SINGLE_SUCCESS;
            })));
        builder.then(literal("folder").executes(ctx -> {
            HornPlayer.openSongsFolder();
            return SINGLE_SUCCESS;
        }));
        builder.then(literal("band").executes(ctx -> {
            List<String> b = module().bandList();
            ChatUtils.info(b.isEmpty() ? "No band yet: .horn band add <name> (they add you too)." : "Band: %s", String.join(", ", b));
            return SINGLE_SUCCESS;
        }).then(literal("add").then(argument("name", StringArgumentType.word()).executes(ctx -> {
            String n = StringArgumentType.getString(ctx, "name");
            if (module().bandAdd(n)) ChatUtils.info("Added %s. They need to add you too, and both of you need the same song file.", n);
            else ChatUtils.warning("\"%s\" isn't a player name.", n);
            return SINGLE_SUCCESS;
        }))).then(literal("remove").then(argument("name", StringArgumentType.word()).executes(ctx -> {
            module().bandRemove(StringArgumentType.getString(ctx, "name"));
            ChatUtils.info("Band: %s", String.join(", ", module().bandList()));
            return SINGLE_SUCCESS;
        }))));
        builder.then(literal("stop").executes(ctx -> {
            HornPlayer h = module();
            if (h.isActive()) h.toggle();
            return SINGLE_SUCCESS;
        }));
    }
}
