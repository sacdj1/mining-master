package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.ItemLooks;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * GUI Helpers, Processor Outputs: a panel beside the Processor menu listing every item in it that can be processed
 * (jobs, the item being set up) and what it turns into: output icons with ×count, and the odds of chance outputs
 * (hidden ones show "?" unless Item Info reveals them). Hover an output for its tooltip.
 */
public final class ProcessorOutputs {
    private ProcessorOutputs() {}

    private static final int PAD = 5, ROW = 18, OUT = 12;
    private static final String TITLE = "⚙ Processor Outputs";

    private record Entry(ItemStack input, String name, int count, List<ItemLooks.Output> outputs) {}

    /** From AbstractContainerScreenMixin extractLabels (pose at the menu's corner; mouse in screen coordinates). */
    public static void draw(GuiGraphicsExtractor g, Font font, AbstractContainerScreen<?> scr, int left, int top, int imageWidth, int mouseX, int mouseY) {
        GuiHelpers gh = GuiHelpers.active();
        var mc = net.minecraft.client.Minecraft.getInstance();
        if (gh == null || !gh.processorOutputs.get() || mc.player == null || !ProcessorBars.isProcessorMenu(scr)) return;

        // every processable item in the menu, once per name (counted)
        Map<String, Entry> items = new LinkedHashMap<>();
        for (Slot sl : scr.getMenu().slots) {
            if (sl.container == mc.player.getInventory() || !sl.hasItem()) continue;
            if (ProcessorBars.finishedSlot(sl.index)) continue; // finished products waiting to be collected, not jobs
            ItemStack st = sl.getItem();
            String name = st.getHoverName().getString().replaceAll("\\p{Cf}", "").strip();
            if (name.isEmpty()) continue;
            String key = name.toLowerCase(Locale.ROOT);
            Entry e = items.get(key);
            if (e != null) { items.put(key, new Entry(e.input(), e.name(), e.count() + st.getCount(), e.outputs())); continue; }
            List<ItemLooks.Output> outs = ItemLooks.outputs(st);
            if (outs.isEmpty()) outs = ItemLooks.outputs(ItemLooks.byName(name)); // a job shown as a plain copy: its known data
            if (outs.isEmpty()) continue;
            items.put(key, new Entry(st, name, st.getCount(), outs));
        }
        if (items.isEmpty()) return;

        SavedRecipes.colours();
        boolean reveal = ItemInfo.revealHiddenOutputs();
        List<Entry> list = new ArrayList<>(items.values());

        // size: widest of the names and the output rows
        int w = font.width(TITLE) + 2 * PAD;
        for (Entry e : list) {
            w = Math.max(w, 2 * PAD + 18 + font.width(e.name() + (e.count() > 1 ? "  ×" + e.count() : "")));
            int ow = 2 * PAD + 18;
            for (var o : e.outputs()) ow += OUT + 2 + (int) (font.width(label(o, reveal, rolls(e, gh))) * 0.75f) + 6;
            w = Math.max(w, ow);
        }
        w = Math.min(w, 220);
        int h = 14 + list.size() * (ROW + OUT + 4) + PAD;

        // right of the menu, or left if there's no room
        int x = imageWidth + 4;
        if (left + x + w > scr.width - 2) x = -w - 4;
        int y = 0;
        int ax = left + x, ay = top + y; // screen coordinates of the panel

        g.fill(x, y, x + w, y + h, SavedRecipes.BG);
        g.fill(x, y, x + w, y + 1, SavedRecipes.BORDER);
        g.fill(x, y + h - 1, x + w, y + h, SavedRecipes.BORDER);
        g.fill(x, y, x + 1, y + h, SavedRecipes.BORDER);
        g.fill(x + w - 1, y, x + w, y + h, SavedRecipes.BORDER);
        g.fill(x + 1, y + 1, x + w - 1, y + 12, SavedRecipes.HEADER);
        g.text(font, fit(font, TITLE, w - 2 * PAD), x + PAD, y + 3, SavedRecipes.TEXT, true);

        int ry = y + 14;
        List<Component> tip = null;
        for (Entry e : list) {
            g.item(e.input(), x + PAD, ry);
            String head = e.name() + (e.count() > 1 ? "  ×" + e.count() : "");
            g.text(font, fit(font, head, w - 2 * PAD - 18), x + PAD + 18, ry + 4, SavedRecipes.TEXT, false);
            int ox = x + PAD + 18, oy = ry + ROW;
            g.text(font, "→", x + PAD + 6, oy + 2, SavedRecipes.DIM, false);
            for (var o : e.outputs()) {
                boolean chance = o.oneIn() > 1;
                ItemStack look = chance && !reveal ? null : ItemLooks.get(o.id());
                if (ox + OUT > x + w - PAD) break;
                if (look != null) {
                    g.pose().pushMatrix();
                    g.pose().translate(ox, oy);
                    g.pose().scale(OUT / 16f, OUT / 16f);
                    g.item(look, 0, 0);
                    g.pose().popMatrix();
                } else {
                    g.text(font, "?", ox + 3, oy + 2, 0xFFFF55FF, true);
                }
                String t = label(o, reveal, rolls(e, gh));
                int tx = ox + OUT + 2;
                g.pose().pushMatrix();
                g.pose().translate(tx, oy + 3);
                g.pose().scale(0.75f, 0.75f);
                g.text(font, t, 0, 0, chance ? 0xFFFF78FF : SavedRecipes.GREEN, true);
                g.pose().popMatrix();
                int ow = OUT + 2 + (int) (font.width(t) * 0.75f);
                if (mouseX >= ax + (ox - x) && mouseX < ax + (ox - x) + ow && mouseY >= ay + (oy - y) && mouseY < ay + (oy - y) + OUT) {
                    tip = new ArrayList<>();
                    if (look != null) tip.add(look.getHoverName());
                    else tip.add(Component.literal(chance ? "Hidden chance output" : o.id()).withColor(0xFF55FF));
                    tip.add(Component.literal(o.count() + " per roll" + (chance ? " · " + pct(100 / o.oneIn()) + " chance (1 in " + trim(o.oneIn()) + ")" : ""))
                        .withColor(SavedRecipes.DIM & 0xFFFFFF));
                    int r = e.count() / 5;
                    if (r > 0) tip.add(Component.literal(e.count() + " in = " + r + " roll" + (r == 1 ? "" : "s") + " (5 each) \u2192 "
                        + (chance ? "about " + trim(o.count() * r / o.oneIn()) + " expected" : "\u00D7" + o.count() * r) + (e.count() % 5 > 0 ? ", " + e.count() % 5 + " left over" : ""))
                        .withColor(SavedRecipes.DIM & 0xFFFFFF));
                }
                ox += ow + 6;
            }
            ry += ROW + OUT + 4;
        }
        if (tip != null) g.setComponentTooltipForNextFrame(font, tip, mouseX, mouseY);
    }

    /** Rolls for processor-output-totals (inputs / 5), or 1 to show per roll. */
    private static int rolls(Entry e, GuiHelpers gh) {
        return gh.processorOutputTotals.get() ? Math.max(1, e.count() / 5) : 1;
    }

    private static String label(ItemLooks.Output o, boolean reveal, int rolls) {
        boolean chance = o.oneIn() > 1;
        if (chance) {
            String t = (o.count() > 1 ? "×" + o.count() + " " : "") + pct(100 / o.oneIn());
            return rolls > 1 ? t + " ~" + trim(o.count() * rolls / o.oneIn()) : t;
        }
        return "×" + o.count() * rolls;
    }

    private static String pct(double p) {
        return (p >= 10 ? String.format(Locale.ROOT, "%.0f", p) : p >= 1 ? String.format(Locale.ROOT, "%.1f", p) : String.format(Locale.ROOT, "%.2f", p)) + "%";
    }

    private static String trim(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
    }

    private static String fit(Font font, String s, int max) {
        if (font.width(s) <= max) return s;
        while (!s.isEmpty() && font.width(s + "…") > max) s = s.substring(0, s.length() - 1);
        return s + "…";
    }
}
