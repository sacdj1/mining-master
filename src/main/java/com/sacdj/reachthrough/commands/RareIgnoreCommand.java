package com.sacdj.reachthrough.commands;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.sacdj.reachthrough.ItemLooks;
import com.sacdj.reachthrough.modules.Alerts;
import meteordevelopment.meteorclient.commands.Command;
import meteordevelopment.meteorclient.systems.modules.Modules;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Alerts' rare-drop-ignore list: .rareignore = list it; .rareignore &lt;item&gt; = add (or take off) an item, suggesting
 * every DF item seen so far; .rareignore remove &lt;item&gt;; .rareignore clear.
 */
public class RareIgnoreCommand extends Command {
    public RareIgnoreCommand() {
        super("rareignore", "Items that never count as a rare drop (Alerts). .rareignore <item> adds or removes one / .rareignore remove <item> / .rareignore clear", "raredropignore");
    }

    private static Alerts alerts() {
        return Modules.get().get(Alerts.class);
    }

    private static String find(List<String> list, String name) {
        for (String s : list) if (s.trim().equalsIgnoreCase(name.trim())) return s;
        return null;
    }

    private static void set(List<String> list) {
        alerts().rareIgnore.set(list);
        meteordevelopment.meteorclient.systems.Systems.save();
    }

    @Override
    public void build(LiteralArgumentBuilder<ClientSuggestionProvider> builder) {
        builder.executes(ctx -> {
            List<String> l = alerts().rareIgnore.get();
            if (l.isEmpty()) info("No items ignored for rare drops. Use .rareignore <item> (%d items known).", ItemLooks.knownNames().size());
            else info("Not counted as rare drops (%d): %s.", l.size(), String.join(", ", l));
            return SINGLE_SUCCESS;
        });
        builder.then(literal("clear").executes(ctx -> {
            set(new ArrayList<>());
            info("Rare drop ignore list cleared.");
            return SINGLE_SUCCESS;
        }));
        builder.then(literal("remove").then(argument("item", StringArgumentType.greedyString())
            .suggests((ctx, b) -> {
                String cur = b.getRemaining().toLowerCase(Locale.ROOT);
                for (String s : alerts().rareIgnore.get()) if (s.toLowerCase(Locale.ROOT).startsWith(cur)) b.suggest(s);
                return b.buildFuture();
            })
            .executes(ctx -> {
                String q = StringArgumentType.getString(ctx, "item");
                List<String> l = new ArrayList<>(alerts().rareIgnore.get());
                String had = find(l, q);
                if (had == null) error("\"%s\" isn't on the list.", q);
                else {
                    l.remove(had);
                    set(l);
                    info("%s counts as a rare drop again.", had);
                }
                return SINGLE_SUCCESS;
            })));
        builder.then(argument("item", StringArgumentType.greedyString())
            .suggests((ctx, b) -> {
                String cur = b.getRemaining().toLowerCase(Locale.ROOT);
                for (String n : ItemLooks.knownNames()) if (n.toLowerCase(Locale.ROOT).startsWith(cur)) b.suggest(n);
                if (cur.length() >= 2) for (String n : ItemLooks.knownNames()) {
                    String lc = n.toLowerCase(Locale.ROOT);
                    if (!lc.startsWith(cur) && lc.contains(cur)) b.suggest(n);
                }
                return b.buildFuture();
            })
            .executes(ctx -> {
                String q = StringArgumentType.getString(ctx, "item").trim();
                List<String> l = new ArrayList<>(alerts().rareIgnore.get());
                String had = find(l, q);
                if (had != null) {
                    l.remove(had);
                    set(l);
                    info("%s counts as a rare drop again.", had);
                    return SINGLE_SUCCESS;
                }
                String name = q;
                for (String n : ItemLooks.knownNames()) if (n.equalsIgnoreCase(q)) name = n;
                l.add(name);
                set(l);
                boolean known = ItemLooks.idOf(name) != null || name.contains("_");
                info("%s no longer counts as a rare drop.%s", name, known ? "" : " (Not seen in the game yet: check the spelling.)");
                return SINGLE_SUCCESS;
            }));
    }
}
