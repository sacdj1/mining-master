package com.sacdj.reachthrough.commands;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.sacdj.reachthrough.modules.BlockGuard;
import meteordevelopment.meteorclient.commands.Command;
import meteordevelopment.meteorclient.systems.modules.Modules;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/**
 * Edit Block Guard's breakable-blocks list from chat.
 *   .guard stone dirt          add blocks (several at once)
 *   .guard remove stone        take blocks off (several at once)
 *   .guard list                show the list
 *   .guard clear               empty the list (Block Guard then does nothing)
 */
public class GuardCommand extends Command {
    public GuardCommand() {
        super("guard", "Edit Block Guard's breakable blocks: .guard <blocks...>, .guard remove <blocks...>, .guard list, .guard clear.", "blockguard");
    }

    @Override
    public void build(LiteralArgumentBuilder<ClientSuggestionProvider> builder) {
        builder.executes(ctx -> {
            list();
            return SINGLE_SUCCESS;
        });
        builder.then(argument("args", StringArgumentType.greedyString())
            .suggests((ctx, b) -> suggest(b))
            .executes(ctx -> {
                run(StringArgumentType.getString(ctx, "args").trim());
                return SINGLE_SUCCESS;
            }));
    }

    private BlockGuard module() {
        Modules m = Modules.get();
        return m == null ? null : m.get(BlockGuard.class);
    }

    /** "stone" or "minecraft:stone" -> the block, or null if there's no such block. */
    private static Block block(String word) {
        Identifier id = Identifier.tryParse(word.contains(":") ? word : "minecraft:" + word);
        if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) return null;
        return BuiltInRegistries.BLOCK.getValue(id);
    }

    private static String name(Block b) {
        Identifier id = BuiltInRegistries.BLOCK.getKey(b);
        return "minecraft".equals(id.getNamespace()) ? id.getPath() : id.toString();
    }

    private void run(String input) {
        BlockGuard g = module();
        if (g == null) return;
        String[] w = input.toLowerCase(Locale.ROOT).split("\\s+");
        switch (w[0]) {
            case "list" -> list();
            case "clear" -> {
                g.setBlocks(List.of());
                info("Block Guard list cleared - it does nothing until you add a block.");
            }
            case "remove", "delete", "del" -> {
                if (w.length < 2) {
                    error("Usage: .guard remove <blocks...>");
                    return;
                }
                List<Block> list = g.blocks();
                for (int i = 1; i < w.length; i++) {
                    Block b = block(w[i]);
                    if (b != null && list.remove(b)) info("Removed %s.", name(b));
                    else warning("%s isn't on the list.", w[i]);
                }
                g.setBlocks(list);
            }
            default -> {
                for (String word : w) {
                    if (block(word) == null) {
                        error("\"%s\" isn't a block id - nothing was added.", word);
                        return;
                    }
                }
                List<Block> list = g.blocks();
                for (String word : w) {
                    Block b = block(word);
                    if (list.contains(b)) info("%s is already on the list.", name(b));
                    else {
                        list.add(b);
                        info("Added %s.", name(b));
                    }
                }
                g.setBlocks(list);
                if (!g.isActive()) warning("Block Guard is off - turn it on for the list to apply.");
            }
        }
    }

    private void list() {
        BlockGuard g = module();
        if (g == null) return;
        List<Block> list = g.blocks();
        if (list.isEmpty()) {
            info("Block Guard list is empty (so it does nothing). Add blocks with .guard <blocks...>.");
            return;
        }
        info("Block Guard (%s) - only these can be broken:", g.isActive() ? "on" : "off");
        for (Block b : list) info(" - " + name(b));
    }

    /** First word: subcommands + block ids. Later words: block ids, or the listed blocks after "remove". */
    private CompletableFuture<Suggestions> suggest(SuggestionsBuilder b) {
        String rem = b.getRemaining().toLowerCase(Locale.ROOT);
        int sp = rem.lastIndexOf(' ');
        SuggestionsBuilder sb = b.createOffset(b.getStart() + sp + 1);
        String cur = rem.substring(sp + 1);
        if (rem.startsWith("remove ")) {
            BlockGuard g = module();
            if (g != null) for (Block bl : g.blocks()) if (name(bl).startsWith(cur)) sb.suggest(name(bl));
            return sb.buildFuture();
        }
        if (sp < 0) for (String s : List.of("list", "clear", "remove")) if (s.startsWith(cur)) sb.suggest(s);
        if (sp < 0 || !(rem.startsWith("list") || rem.startsWith("clear"))) {
            int n = 0;
            for (var id : BuiltInRegistries.BLOCK.keySet()) {
                if (id.getPath().startsWith(cur)) {
                    sb.suggest(id.getPath());
                    if (++n > 200) break;
                }
            }
        }
        return sb.buildFuture();
    }
}
