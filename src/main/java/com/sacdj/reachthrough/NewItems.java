package com.sacdj.reachthrough;

import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.Map;

/**
 * Items you picked up recently, for Item Info's only-new option. Tracked by kind (hypercube:id, or item + name), not
 * by slot: moving an item around your inventory doesn't make it new, getting more of it (or a kind you didn't have)
 * does. What you have when you join counts as old.
 */
public final class NewItems {
    private static final Map<String, Long> NEW_SINCE = new HashMap<>();
    private static Map<String, Integer> last;
    private static Object lastLevel;

    private NewItems() {}

    public static String key(ItemStack stack) {
        String id = ItemIds.id(stack);
        return id.isEmpty() ? BuiltInRegistries.ITEM.getKey(stack.getItem()) + "|" + stack.getHoverName().getString() : id;
    }

    /** Every tick. durationMs 0 = new until hovered; countMore = getting more of a kind you already had counts too. */
    public static void tick(long durationMs, boolean countMore, boolean clearOnHover) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            last = null;
            NEW_SINCE.clear();
            return;
        }
        Map<String, Integer> now = new HashMap<>();
        Inventory inv = mc.player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) add(now, inv.getItem(i));
        add(now, mc.player.containerMenu.getCarried()); // on the cursor while you move it: still yours
        long t = System.currentTimeMillis();
        if (last == null || mc.level != lastLevel) {
            lastLevel = mc.level; // joined or changed world: what you have now is the baseline
            NEW_SINCE.clear();
        } else {
            for (Map.Entry<String, Integer> e : now.entrySet()) {
                int before = last.getOrDefault(e.getKey(), 0);
                if (e.getValue() > before && (before == 0 || countMore)) NEW_SINCE.put(e.getKey(), t);
            }
        }
        last = now;
        NEW_SINCE.keySet().removeIf(k -> !now.containsKey(k)); // gone from the inventory
        if (durationMs > 0) NEW_SINCE.values().removeIf(since -> t - since > durationMs);
        if (clearOnHover && mc.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?> scr) {
            var hovered = ((com.sacdj.reachthrough.mixin.AbstractContainerScreenAccessor) scr).reachthrough$hoveredSlot();
            if (hovered != null && hovered.hasItem() && hovered.container == inv) NEW_SINCE.remove(key(hovered.getItem()));
        }
    }

    private static void add(Map<String, Integer> m, ItemStack s) {
        if (s != null && !s.isEmpty()) m.merge(key(s), s.getCount(), Integer::sum);
    }

    /** True if this kind of item was picked up recently (and not hovered since). */
    public static boolean isNew(ItemStack stack) {
        return stack != null && !stack.isEmpty() && !NEW_SINCE.isEmpty() && NEW_SINCE.containsKey(key(stack));
    }
}
