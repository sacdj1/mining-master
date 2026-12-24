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
 *   .block coal_ore iron_ore gold    several blocks at once, all with the same colours
 *   .block coal_ore white black iron_ore brown gray   each block with its own colours
 *   .block remove coal_ore           take it off the list
 *   .block list                      show the list
 *   .block clear                     empty the list
 */
public class BlockCommand extends Command {
    public BlockCommand() {
        super("block", "Add/remove blocks for Block Highlight: .block <block> [fill colour] [border colour] [more blocks with their colours...], .block remove <block>, .block list, .block clear.", "highlight");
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
        String[] w = input.toLowerCase(Locale.ROOT).replace(',', ' ').trim().split("\\s+");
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
                // groups: one or more blocks, then up to two colours (fill, border) for the blocks of that group;
                // the first word is always a block, blocks at the end with no colours get none
                List<String[]> adds = new java.util.ArrayList<>(); // {block, colours}
                List<String> pending = new java.util.ArrayList<>();
                List<String> cols = new java.util.ArrayList<>();
                for (int i = 0; i <= w.length; i++) {
                    boolean colour = i < w.length && i > 0 && BlockHighlight.isColor(w[i]);
                    if (colour) {
                        if (pending.isEmpty() || cols.size() == 2) {
                            error("Too many colours before \"%s\": each block (or group of blocks) takes a fill and a border colour at most.", w[i]);
                            return;
                        }
                        cols.add(w[i]);
                        continue;
                    }
                    if (!cols.isEmpty() || i == w.length) { // a group ended
                        String c = String.join(" ", cols);
                        for (String blk : pending) adds.add(new String[]{blk, c});
                        pending.clear();
                        cols.clear();
                    }
                    if (i < w.length) pending.add(w[i]);
                }
                List<String> lines = bh.lines();
                for (String[] add : adds) {
                    String block = add[0];
                    String line = add[1].isEmpty() ? block : block + " " + add[1];
                    boolean replaced = lines.removeIf(l -> first(l).equals(block));
                    lines.add(line);
                    info("%s %s.", replaced ? "Updated" : "Added", line);
                    if (!matchesAnything(block)) warning("No block id contains \"%s\" - check the spelling.", block);
                }
                bh.setLines(lines);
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

    /** First word: subcommands + block ids. Later words: more block ids and colour names (or the listed blocks after "remove"). */
    private CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggest(SuggestionsBuilder b) {
        String rem = b.getRemaining().toLowerCase(Locale.ROOT);
        int sp = Math.max(rem.lastIndexOf(' '), rem.lastIndexOf(','));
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
            // more blocks, and colours (up to two after each block)
            String[] done = rem.substring(0, sp).replace(',', ' ').trim().split("\\s+");
            int n0 = done.length;
            boolean twoColours = n0 >= 3 && BlockHighlight.isColor(done[n0 - 1]) && BlockHighlight.isColor(done[n0 - 2]);
            if (!twoColours) for (String c : BlockHighlight.colorNames()) if (c.startsWith(cur)) sb.suggest(c);
            {
                int n = 0;
                for (var id : BuiltInRegistries.BLOCK.keySet()) {
                    if (id.getPath().startsWith(cur)) {
                        sb.suggest(id.getPath());
                        if (++n > 200) break;
                    }
                }
            }
        }
        return sb.buildFuture();
    }
}
