package com.sacdj.reachthrough;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * .items &lt;text&gt;: while set, Item Info's marks only show on items whose name or lore contains the text (several
 * searches split by , or |), and those items flash in cycling colours in menus, the hotbar and the Inventory HUD.
 */
public final class ItemSearch {
    private ItemSearch() {}

    private static String query;
    private static List<String> terms = List.of();
    private static int version;
    private static final Map<ItemStack, int[]> cache = new WeakHashMap<>(); // {version, 1/0}

    public static boolean active() {
        return query != null;
    }

    public static String query() {
        return query;
    }

    public static void set(String q) {
        List<String> t = new ArrayList<>();
        if (q != null) for (String part : q.split("[,|]")) {
            String p = clean(part);
            if (!p.isEmpty()) t.add(p);
        }
        query = t.isEmpty() ? null : q.strip();
        terms = List.copyOf(t);
        version++;
        cache.clear();
    }

    private static String clean(String s) {
        return s.replaceAll("\\p{Cf}", "").strip().toLowerCase(Locale.ROOT);
    }

    /** The item's name or lore contains one of the searches. */
    public static boolean matches(ItemStack st) {
        if (query == null || st == null || st.isEmpty()) return false;
        int[] c = cache.get(st);
        if (c != null && c[0] == version) return c[1] == 1;
        StringBuilder sb = new StringBuilder(st.getHoverName().getString());
        ItemLore lore = st.get(DataComponents.LORE);
        if (lore != null) for (Component l : lore.lines()) sb.append('\n').append(l.getString());
        String text = clean(sb.toString());
        boolean hit = false;
        for (String t : terms) if (text.contains(t)) { hit = true; break; }
        cache.put(st, new int[] {version, hit ? 1 : 0});
        return hit;
    }

    /** Item Info marks on this item stay hidden (a search is on and it doesn't match). */
    public static boolean hides(ItemStack st) {
        return query != null && st != null && !st.isEmpty() && !matches(st);
    }

    /** Behind an item at x, y (its 16x16 corner): a flashing tint and frame if it matches. */
    public static void drawHighlight(GuiGraphicsExtractor g, ItemStack st, int x, int y) {
        if (!matches(st)) return;
        long now = System.currentTimeMillis();
        float hue = (now % 1500) / 1500f;
        int rgb = java.awt.Color.HSBtoRGB(hue, 0.9f, 1f) & 0xFFFFFF;
        double pulse = 0.5 + 0.5 * Math.sin(now / 120.0);
        int tint = ((int) (70 + 80 * pulse) << 24) | rgb;
        int frame = 0xFF000000 | rgb;
        g.fill(x, y, x + 16, y + 16, tint);
        g.fill(x - 1, y - 1, x + 17, y, frame);
        g.fill(x - 1, y + 16, x + 17, y + 17, frame);
        g.fill(x - 1, y, x, y + 16, frame);
        g.fill(x + 16, y, x + 17, y + 16, frame);
    }
}
