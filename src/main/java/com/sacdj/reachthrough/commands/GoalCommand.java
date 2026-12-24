package com.sacdj.reachthrough.commands;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.sacdj.reachthrough.Enchants;
import com.sacdj.reachthrough.Progression;
import com.sacdj.reachthrough.Recipes;
import meteordevelopment.meteorclient.commands.Command;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;

import java.util.List;
import java.util.Locale;

/**
 * Goals for the Progression HUD, as many as you like:
 * .goal = list them; .goal &lt;item&gt; [count] = add an item; .goal enchant &lt;enchant&gt; &lt;level&gt; = add an enchant level;
 * .goal remove &lt;text&gt; = remove the goals it matches; .goal clear = remove all.
 */
public class GoalCommand extends Command {
    public GoalCommand() {
        super("goal", "Goals to work towards (several at once); the Progression HUD guides you. .goal <item> [count] / .goal enchant <enchant> <level> / .goal remove <goal> / .goal clear");
    }

    @Override
    public void build(LiteralArgumentBuilder<ClientSuggestionProvider> builder) {
        builder.executes(ctx -> {
            List<Progression.Goal> g = Progression.goals();
            if (g.isEmpty()) info("No goals. Use .goal <item> or .goal enchant <enchant> <level> (%d recipes known).", Recipes.all().size());
            else info("Goals: %s.", String.join(", ", g.stream().map(Progression.Goal::label).toList()));
            return SINGLE_SUCCESS;
        });
        builder.then(literal("clear").executes(ctx -> {
            Progression.clearGoals();
            info("Goals cleared.");
            return SINGLE_SUCCESS;
        }));
        builder.then(literal("remove").then(argument("goal", StringArgumentType.greedyString())
            .suggests((ctx, b) -> {
                String cur = b.getRemaining().toLowerCase(Locale.ROOT);
                for (Progression.Goal g : Progression.goals()) if (g.label().toLowerCase(Locale.ROOT).startsWith(cur)) b.suggest(g.label());
                return b.buildFuture();
            })
            .executes(ctx -> {
                String q = StringArgumentType.getString(ctx, "goal");
                int n = Progression.removeGoal(q);
                if (n == 0) error("No goal matches \"%s\".", q);
                else info("Removed %d goal%s.", n, n == 1 ? "" : "s");
                return SINGLE_SUCCESS;
            })));
        builder.then(literal("enchant").then(argument("enchant", StringArgumentType.word())
            .suggests((ctx, b) -> {
                String cur = b.getRemaining().toLowerCase(Locale.ROOT);
                for (String e : Enchants.known()) if (Enchants.key(e).startsWith(cur)) b.suggest(Enchants.key(e));
                return b.buildFuture();
            })
            .then(argument("level", IntegerArgumentType.integer(1, 100)).executes(ctx -> {
                String e = StringArgumentType.getString(ctx, "enchant");
                int lv = IntegerArgumentType.getInteger(ctx, "level");
                int max = Enchants.maxLevel(e);
                if (max > 0 && lv > max) {
                    error("%s only goes up to level %d.", Enchants.name(e), max);
                    return SINGLE_SUCCESS;
                }
                Progression.addGoal(new Progression.Goal(null, 1, e, lv));
                info("Goal added: %s %s.%s", Enchants.name(e), Progression.roman(lv),
                    Enchants.known().stream().anyMatch(k -> Enchants.key(k).equals(Enchants.key(e))) ? ""
                        : " Its costs aren't known yet: open its menu at the enchanting table and they're learned.");
                return SINGLE_SUCCESS;
            }))));
        builder.then(argument("item", StringArgumentType.greedyString())
            .suggests((ctx, b) -> {
                String cur = b.getRemaining().toLowerCase(Locale.ROOT);
                for (Recipes.Recipe r : Recipes.all()) if (r.output().toLowerCase(Locale.ROOT).startsWith(cur)) b.suggest(r.output());
                return b.buildFuture();
            })
            .executes(ctx -> {
                String q = StringArgumentType.getString(ctx, "item").trim();
                // "Netherite Ingot 4" = four of them
                int count = 1;
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(.+?)\\s+(?:x\\s*)?(\\d+)$").matcher(q);
                if (m.matches() && Recipes.get(q) == null) { q = m.group(1).trim(); count = Math.max(1, Integer.parseInt(m.group(2))); }
                Recipes.Recipe r = Recipes.get(q);
                if (r == null) {
                    String low = q.toLowerCase(Locale.ROOT);
                    List<Recipes.Recipe> hits = Recipes.all().stream().filter(x -> x.output().toLowerCase(Locale.ROOT).contains(low)).toList();
                    if (hits.size() == 1) r = hits.get(0);
                    else if (hits.size() > 1) {
                        error("\"%s\" matches %d recipes: %s", q, hits.size(), String.join(", ", hits.stream().map(Recipes.Recipe::output).toList()));
                        return SINGLE_SUCCESS;
                    }
                }
                if (r == null) {
                    error("No recipe known for \"%s\". Open it once in the Recipes menu and it's learned.", q);
                    return SINGLE_SUCCESS;
                }
                Progression.addGoal(new Progression.Goal(r.output(), count, null, 0));
                info("Goal added: %s%s (%d goal%s). Add the Progression HUD element to follow them.", r.output(), count > 1 ? " ×" + count : "",
                    Progression.goals().size(), Progression.goals().size() == 1 ? "" : "s");
                return SINGLE_SUCCESS;
            }));
    }
}
