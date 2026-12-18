package com.sacdj.reachthrough.commands;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.sacdj.reachthrough.ItemSearch;
import meteordevelopment.meteorclient.commands.Command;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;
import net.minecraft.world.item.ItemStack;

/** .items &lt;text&gt; = only searched items keep their Item Info marks and they flash; .items clear = back to normal. */
public class ItemsCommand extends Command {
    public ItemsCommand() {
        super("items", "Search items by name / lore: matches flash and only they keep Item Info marks (inventory, menus, hotbar, Inventory HUD). "
            + ".items <text> (split several with , or |), .items clear.");
    }

    @Override
    public void build(LiteralArgumentBuilder<ClientSuggestionProvider> builder) {
        builder.executes(ctx -> {
            if (ItemSearch.active()) info("Searching items for: %s (%d in your inventory). .items clear to stop.", ItemSearch.query(), count());
            else info("Usage: .items <name or lore text> (several: a, b or a | b) - .items clear to stop.");
            return SINGLE_SUCCESS;
        });
        builder.then(literal("clear").executes(ctx -> clear()));
        builder.then(literal("off").executes(ctx -> clear()));
        builder.then(argument("text", StringArgumentType.greedyString()).executes(ctx -> {
            ItemSearch.set(StringArgumentType.getString(ctx, "text"));
            if (!ItemSearch.active()) { info("Nothing to search for."); return SINGLE_SUCCESS; }
            info("Searching items for: %s - %d match(es) in your inventory.", ItemSearch.query(), count());
            return SINGLE_SUCCESS;
        }));
    }

    private int clear() {
        ItemSearch.set(null);
        info("Item search cleared.");
        return SINGLE_SUCCESS;
    }

    private static int count() {
        var p = mc.player;
        if (p == null) return 0;
        int n = 0;
        var inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (ItemSearch.matches(st)) n += st.getCount();
        }
        return n;
    }
}
