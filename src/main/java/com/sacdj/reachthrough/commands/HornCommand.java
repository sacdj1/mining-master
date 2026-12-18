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
        super("horn", "Horn Player: list the songs in mining-master/songs/, play one (.horn play <file>) or stop.");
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
                HornPlayer h = module();
                h.setSong(StringArgumentType.getString(ctx, "file"));
                if (!h.isActive()) h.toggle();
                h.togglePlay();
                return SINGLE_SUCCESS;
            })));
        builder.then(literal("stop").executes(ctx -> {
            HornPlayer h = module();
            if (h.isActive()) h.toggle();
            return SINGLE_SUCCESS;
        }));
    }
}
