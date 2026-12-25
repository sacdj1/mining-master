package com.sacdj.reachthrough.commands;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.sacdj.reachthrough.Recipes;
import com.sacdj.reachthrough.modules.GuiHelpers;
import meteordevelopment.meteorclient.commands.Command;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Recipe trees: .recipe &lt;item&gt; = the recipe in use (yours or learned) and the other ones seen;
 * .recipe set &lt;Item [xN] = 3 A, B&gt; / &lt;Item = none&gt; / &lt;Item = #2&gt; = your own (GUI Helpers recipe-overrides);
 * .recipe reset &lt;item&gt; = back to the learned one; .recipe overrides = list yours.
 */
public class RecipeCommand extends Command {
    public RecipeCommand() {
        super("recipe", "Recipe trees: .recipe <item> shows it / .recipe set <Item = 3 A, B> / <Item = none> / <Item = #2> / .recipe reset <item> / .recipe overrides", "recipes");
    }

    private static List<String> list() {
        return GuiHelpers.s().recipeOverrides.get();
    }

    private static void save(List<String> l) {
        GuiHelpers.s().recipeOverrides.set(l);
        meteordevelopment.meteorclient.systems.Systems.save();
    }

    private static int removeFor(List<String> l, String item) {
        int before = l.size();
        l.removeIf(s -> {
            var e = Recipes.parseOverride(s);
            return e != null && Recipes.key(e.getKey()).equals(Recipes.key(item));
        });
        return before - l.size();
    }

    private static String describe(Recipes.Recipe r) {
        List<String> parts = new ArrayList<>();
        r.ingredients().forEach((n, c) -> parts.add(c + " " + n));
        return (r.count() > 1 ? r.count() + "x " : "") + r.output() + " = " + String.join(", ", parts) + (r.tier().isEmpty() ? "" : " (" + r.tier() + ")");
    }

    private static java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> items(com.mojang.brigadier.suggestion.SuggestionsBuilder b) {
        String cur = b.getRemaining().toLowerCase(Locale.ROOT);
        for (Recipes.Recipe r : Recipes.all()) if (r.output().toLowerCase(Locale.ROOT).startsWith(cur)) b.suggest(r.output());
        return b.buildFuture();
    }

    @Override
    public void build(LiteralArgumentBuilder<ClientSuggestionProvider> builder) {
        builder.then(literal("overrides").executes(ctx -> {
            if (list().isEmpty()) info("No recipe overrides. Add one with .recipe set <Item = 3 A, B> (or in GUI Helpers > Recipe Trees).");
            else for (String s : list()) info("%s%s", s, Recipes.parseOverride(s) == null ? "  (doesn't parse: Item [xN] = 3 A, B / none / #2)" : "");
            return SINGLE_SUCCESS;
        }));
        builder.then(literal("set").then(argument("recipe", StringArgumentType.greedyString())
            .suggests((ctx, b) -> {
                String cur = b.getRemaining();
                if (!cur.contains("=")) {
                    for (Recipes.Recipe r : Recipes.all()) if (r.output().toLowerCase(Locale.ROOT).startsWith(cur.toLowerCase(Locale.ROOT))) b.suggest(Recipes.overrideLine(r));
                }
                return b.buildFuture();
            })
            .executes(ctx -> {
                String line = StringArgumentType.getString(ctx, "recipe").trim();
                var e = Recipes.parseOverride(line);
                if (e == null) {
                    error("Write it as: Item = 3 Iron Ingot, 2 Coal (Item x2 = ... if it makes 2), Item = none, or Item = #2.");
                    return SINGLE_SUCCESS;
                }
                List<String> l = new ArrayList<>(list());
                removeFor(l, e.getKey());
                l.add(line);
                save(l);
                Recipes.Recipe now = Recipes.get(e.getKey());
                info("Recipe for %s set: %s.", e.getKey(), e.getValue().none() ? "none (a raw material)" : now == null ? line + " (no such learned recipe)" : describe(now));
                return SINGLE_SUCCESS;
            })));
        builder.then(literal("reset").then(argument("item", StringArgumentType.greedyString())
            .suggests((ctx, b) -> {
                String cur = b.getRemaining().toLowerCase(Locale.ROOT);
                for (String s : list()) {
                    var e = Recipes.parseOverride(s);
                    if (e != null && e.getKey().toLowerCase(Locale.ROOT).startsWith(cur)) b.suggest(e.getKey());
                }
                return b.buildFuture();
            })
            .executes(ctx -> {
                String item = StringArgumentType.getString(ctx, "item").trim();
                List<String> l = new ArrayList<>(list());
                if (removeFor(l, item) == 0) error("%s has no override.", item);
                else {
                    save(l);
                    Recipes.Recipe r = Recipes.get(item);
                    info("%s uses the learned recipe again%s.", item, r == null ? " (none learned yet)" : ": " + describe(r));
                }
                return SINGLE_SUCCESS;
            })));
        builder.then(argument("item", StringArgumentType.greedyString())
            .suggests((ctx, b) -> items(b))
            .executes(ctx -> {
                String item = StringArgumentType.getString(ctx, "item").trim();
                Recipes.Recipe used = Recipes.get(item);
                boolean own = Recipes.overridden(item);
                if (used == null) info("%s: %s.", item, own ? "none (your override: a raw material)" : "no recipe known (view it in a recipe menu, or .recipe set)");
                else info("%s%s", describe(used), own ? "  (your override)" : "  (learned)");
                List<Recipes.Recipe> seen = Recipes.learnedVariants(item);
                for (int i = 0; i < seen.size(); i++) {
                    if (seen.size() > 1 || seen.get(i) != used) info("  #%d%s: %s", i + 1, seen.get(i) == used ? " (in use)" : "", describe(seen.get(i)));
                }
                if (seen.size() > 1) info("  Use another with .recipe set %s = #2", item);
                return SINGLE_SUCCESS;
            }));
    }
}
