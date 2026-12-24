package com.sacdj.reachthrough;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.util.List;
import java.util.Locale;

/** DiamondFire item ids: the hypercube:id tag (e.g. compressed_perfect_ruby), steadier than names, which carry colours and symbols. */
public final class ItemIds {
    private ItemIds() {}

    /** The item's hypercube:id, or "" if it has none. */
    public static String id(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return "";
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null || data.isEmpty()) return "";
        return data.copyTag().getCompoundOrEmpty("PublicBukkitValues").getStringOr("hypercube:id", "");
    }

    /** True if the item's id is one of these (any case; spaces count as underscores, so "perfect ruby" works too). */
    public static boolean listed(ItemStack stack, List<String> ids) {
        if (ids.isEmpty()) return false;
        String id = id(stack);
        if (id.isEmpty()) return false;
        for (String s : ids) {
            if (!s.isBlank() && id.equalsIgnoreCase(s.trim().replace(' ', '_').toLowerCase(Locale.ROOT))) return true;
        }
        return false;
    }
}
