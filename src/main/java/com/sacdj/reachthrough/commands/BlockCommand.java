package com.sacdj.reachthrough.commands;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.sacdj.reachthrough.modules.BlockHighlight;
import meteordevelopment.meteorclient.commands.Command;
import meteordevelopment.meteorclient.systems.modules.Modules;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;
import net.minecraft.core.registries.BuiltInRegistries;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/**
 * Edit Block Highlight's list from chat.
 *   .block coal_ore black            add (or change) a block, with fill colour
 *   .block coal_ore black white      ... and border colour
 *   .block remove coal_ore           take it off the list
 *   .block list                      show the list
 *   .block clear                     empty the list
 */
public class BlockCommand extends Command {
    public BlockCommand() {
        super("block", "Add/remove blocks for Block Highlight: .block <block> [fill colour] [border colour], .block remove <block>, .block list, .block clear.", "highlight");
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

    private BlockHighlight module() {
        Modules m = Modules.get();
        return m == null ? null : m.get(BlockHighlight.class);
    }

    private void run(String input) {
        BlockHighlight bh = module();
        if (bh == null) return;
        String[] w = input.toLowerCase(Locale.ROOT).split("\\s+");
        switch (w[0]) {
            case "list" -> list();
            case "clear" -> {
                bh.setLines(List.of());
                info("Block Highlight list cleared.");
            }
            case "remove", "delete", "del" -> {
                if (w.length < 2) {
                    error("Usage: .block remove <block>");
                    return;
                }
                List<String> lines = bh.lines();
                boolean removed = lines.removeIf(l -> first(l).equals(w[1]));
                bh.setLines(lines);
                if (removed) info("Removed %s.", w[1]);
                else warning("%s isn't on the list.", w[1]);
            }
            default -> {
                for (int i = 1; i < w.length; i++) {
                    if (!BlockHighlight.isColor(w[i])) {
                        error("\"%s\" isn't a colour. Use #RRGGBB, #RRGGBBAA or a name: %s", w[i], String.join(", ", BlockHighlight.colorNames()));
                        return;
                    }
                }
                if (w.length > 3) {
                    error("Usage: .block <block> [fill colour] [border colour]");
                    return;
                }
                String line = String.join(" ", w);
                List<String> lines = bh.lines();
                boolean replaced = lines.removeIf(l -> first(l).equals(w[0]));
                lines.add(line);
                bh.setLines(lines);
                info("%s %s.", replaced ? "Updated" : "Added", line);
                if (!matchesAnything(w[0])) warning("No block id contains \"%s\" - check the spelling.", w[0]);
                if (!bh.isActive()) warning("Block Highlight is off - turn it on to see it.");
            }
        }
    }

    private void list() {
        BlockHighlight bh = module();
        if (bh == null) return;
        List<String> lines = bh.lines();
        if (lines.isEmpty()) {
            info("Block Highlight list is empty. Add one with .block <block> [colour].");
            return;
        }
        info("Block Highlight (%s):", bh.isActive() ? "on" : "off");
        for (String l : lines) info(" - " + l);
    }

    private static String first(String line) {
        String t = line.trim().toLowerCase(Locale.ROOT);
        int sp = t.indexOf(' ');
        return sp < 0 ? t : t.substring(0, sp);
    }

    private boolean matchesAnything(String pattern) {
        BlockHighlight bh = module();
        int exact = pattern.startsWith("=") ? (pattern.contains(":") ? 2 : 1) : bh != null ? bh.exactness(pattern) : (pattern.contains(":") ? 2 : 0);
        String m = pattern.startsWith("=") ? pattern.substring(1) : pattern;
        for (var id : BuiltInRegistries.BLOCK.keySet()) {
            if (BlockHighlight.matches(exact, m, id.toString(), id.getPath())) return true;
        }
        return false;
    }

    /** First word: subcommands + block ids. Later words: colour names (or the listed blocks after "remove"). */
    private CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggest(SuggestionsBuilder b) {
        String rem = b.getRemaining().toLowerCase(Locale.ROOT);
        int sp = rem.lastIndexOf(' ');
        SuggestionsBuilder sb = b.createOffset(b.getStart() + sp + 1);
        String cur = rem.substring(sp + 1);
        if (sp < 0) {
            for (String s : List.of("list", "clear", "remove")) if (s.startsWith(cur)) sb.suggest(s);
            int n = 0;
            for (var id : BuiltInRegistries.BLOCK.keySet()) {
                if (id.getPath().startsWith(cur)) {
                    sb.suggest(id.getPath());
                    if (++n > 200) break;
                }
            }
        } else if (rem.startsWith("remove ") && rem.indexOf(' ') == sp) {
            BlockHighlight bh = module();
            if (bh != null) for (String l : bh.lines()) if (first(l).startsWith(cur)) sb.suggest(first(l));
        } else {
            for (String c : BlockHighlight.colorNames()) if (c.startsWith(cur)) sb.suggest(c);
        }
        return sb.buildFuture();
    }
}
