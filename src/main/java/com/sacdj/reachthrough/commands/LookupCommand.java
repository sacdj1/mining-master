package com.sacdj.reachthrough.commands;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.sacdj.reachthrough.BlockDrops;
import com.sacdj.reachthrough.ItemLooks;
import com.sacdj.reachthrough.ItemWorth;
import com.sacdj.reachthrough.Recipes;
import meteordevelopment.meteorclient.commands.Command;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * .lookup &lt;item&gt;: how to get it, from everything the mod has learned - its recipe(s), which items the Processor turns
 * into it (and the odds), which blocks it dropped from (and how often), what it sells for - and what it's used in.
 */
public class LookupCommand extends Command {
    public LookupCommand() {
        super("lookup", "How to get an item: .lookup <item> - recipe, Processor, block drops, sell value, and what it's used in (from what the mod has seen). Shown on the Lookup HUD element when it's on (.lookup clear hides it), else in chat.", "obtain", "howto");
    }

    @Override
    public void build(LiteralArgumentBuilder<ClientSuggestionProvider> builder) {
        builder.then(argument("item", StringArgumentType.greedyString())
            .suggests((ctx, b) -> {
                String cur = b.getRemaining().toLowerCase(Locale.ROOT);
                java.util.Set<String> names = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
                names.addAll(ItemLooks.knownNames());
                for (Recipes.Recipe r : Recipes.all()) names.add(r.output());
                for (String n : names) if (n.toLowerCase(Locale.ROOT).startsWith(cur)) b.suggest(n);
                if (cur.length() >= 2) for (String n : names) if (!n.toLowerCase(Locale.ROOT).startsWith(cur) && n.toLowerCase(Locale.ROOT).contains(cur)) b.suggest(n);
                return b.buildFuture();
            })
            .executes(ctx -> {
                String item = StringArgumentType.getString(ctx, "item").trim();
                if (item.equalsIgnoreCase("clear")) { com.sacdj.reachthrough.hud.LookupHud.show(null); return SINGLE_SUCCESS; }
                lookup(item);
                return SINGLE_SUCCESS;
            }));
    }

    /** What the mod knows about getting an item: ways = one line each (craft / processor / mining), worth (0 = not known), usedIn. */
    public record Result(String name, List<String> ways, double worth, List<String> usedIn) {}

    public static Result find(String q) {
        String name = q;
        for (String n : ItemLooks.knownNames()) if (n.equalsIgnoreCase(q)) name = n;
        Recipes.Recipe main = Recipes.get(q);
        if (main != null) name = main.output();
        String id = ItemLooks.idOf(name);
        List<String> ways = new ArrayList<>();

        // crafting
        List<Recipes.Recipe> recipes = Recipes.variants(name);
        for (int i = 0; i < recipes.size(); i++) {
            Recipes.Recipe r = recipes.get(i);
            List<String> parts = new ArrayList<>();
            r.ingredients().forEach((n, c) -> parts.add(c + " " + n));
            ways.add(String.format("Craft%s: %s%s%s", recipes.size() > 1 ? " #" + (i + 1) : "", (r.count() > 1 ? r.count() + "x from " : "") + String.join(", ", parts),
                r.tier().isEmpty() ? "" : " (" + r.tier() + ")", Recipes.overridden(name) && i == 0 ? " (your override)" : ""));
        }

        // processor: items whose processing gives this one
        if (id != null) {
            Map<String, String> names = ItemLooks.namesById();
            for (var e : names.entrySet()) {
                var look = ItemLooks.get(e.getKey());
                if (look == null) continue;
                for (var o : ItemLooks.outputs(look)) {
                    if (!o.id().equals(id)) continue;
                    String odds = o.oneIn() > 1 ? String.format(Locale.ROOT, " (%s%% chance, 1 in %s)", pct(100 / o.oneIn()), trim(o.oneIn())) : " (always)";
                    ways.add(String.format("Processor: 5 %s \u2192 %s%s", e.getValue(), (o.count() > 1 ? o.count() + "x" : "1"), odds));
                }
            }
        }

        // block drops
        for (var e : BlockDrops.sourcesOf(name).entrySet()) {
            long[] v = e.getValue();
            String block = e.getKey();
            Identifier key = Identifier.tryParse(block);
            if (key != null) block = BuiltInRegistries.BLOCK.getOptional(key).map(b -> b.getName().getString()).orElse(block);
            String chance = v[2] > 0 ? String.format(Locale.ROOT, " %s%% of %d broken", pct(100.0 * v[0] / v[2]), v[2]) : "";
            ways.add(String.format("Mining: drops from %s%s%s", block, chance, v[0] > 0 && v[1] != v[0] ? String.format(Locale.ROOT, ", ~%s at a time", trim((double) v[1] / v[0])) : ""));
        }

        // used in
        List<String> usedIn = new ArrayList<>();
        final String target = name;
        for (Recipes.Recipe r : Recipes.all()) if (r.ingredients().keySet().stream().anyMatch(n -> n.equalsIgnoreCase(q) || n.equalsIgnoreCase(target))) usedIn.add(r.output());
        return new Result(name, ways, ItemWorth.value(name), usedIn);
    }

    public static final String NOT_KNOWN = "Not known yet: view its recipe, see it in a menu, or mine it once and the mod learns it.";

    private void lookup(String q) {
        Result r = find(q);
        boolean hud = com.sacdj.reachthrough.hud.LookupHud.show(q);
        if (hud && !com.sacdj.reachthrough.hud.LookupHud.alsoChat()) return;
        info("How to get %s:", r.name());
        for (String w : r.ways()) info("  %s", w);
        if (r.ways().isEmpty()) info("  %s", NOT_KNOWN);
        if (r.worth() > 0) info("  Sells for %s.", com.sacdj.reachthrough.modules.ItemInfo.money(r.worth()));
        List<String> usedIn = r.usedIn();
        if (!usedIn.isEmpty()) info("  Used in: %s.", String.join(", ", usedIn.subList(0, Math.min(15, usedIn.size()))) + (usedIn.size() > 15 ? " +" + (usedIn.size() - 15) + " more" : ""));
    }

    private static String pct(double p) {
        return p >= 10 ? String.format(Locale.ROOT, "%.0f", p) : p >= 1 ? String.format(Locale.ROOT, "%.1f", p) : String.format(Locale.ROOT, "%.2f", p);
    }

    private static String trim(double v) {
        String s = String.format(Locale.ROOT, "%.1f", v);
        return s.endsWith(".0") ? s.substring(0, s.length() - 2) : s;
    }
}
