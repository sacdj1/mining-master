package com.sacdj.reachthrough.commands;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.sacdj.reachthrough.Progression;
import com.sacdj.reachthrough.Recipes;
import meteordevelopment.meteorclient.commands.Command;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;

import java.util.List;
import java.util.Locale;

/** .goal <item> = guide me to this item (Progression HUD); .goal = show it; .goal clear = no goal. */
public class GoalCommand extends Command {
    public GoalCommand() {
        super("goal", "Pick an item to work towards; the Progression HUD guides you there. .goal <item> / .goal clear");
    }

    @Override
    public void build(LiteralArgumentBuilder<ClientSuggestionProvider> builder) {
        builder.executes(ctx -> {
            String g = Progression.goal();
            if (g == null) info("No goal. Use .goal <item> (%d recipes known).", Recipes.all().size());
            else info("Goal: %s.", g);
            return SINGLE_SUCCESS;
        });
        builder.then(literal("clear").executes(ctx -> {
            Progression.setGoal(null);
            info("Goal cleared.");
            return SINGLE_SUCCESS;
        }));
        builder.then(argument("item", StringArgumentType.greedyString())
            .suggests((ctx, b) -> {
                String cur = b.getRemaining().toLowerCase(Locale.ROOT);
                for (Recipes.Recipe r : Recipes.all()) if (r.output().toLowerCase(Locale.ROOT).startsWith(cur)) b.suggest(r.output());
                return b.buildFuture();
            })
            .executes(ctx -> {
                String q = StringArgumentType.getString(ctx, "item").trim();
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
                Progression.setGoal(r.output());
                info("Goal: %s. Add the Progression HUD element to follow it.", r.output());
                return SINGLE_SUCCESS;
            }));
    }
}
