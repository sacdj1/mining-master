package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.mixin.AbstractContainerScreenAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import org.slf4j.LoggerFactory;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Search bar (GUI Helpers) on menus whose title matches search-menus, e.g. the crafting book: type and every item
 * that doesn't match (name, and lore if search-lore) is greyed out, matches get a frame, and the bar shows how many
 * matched. The text stays when you change page, so you can flip through pages with it. While the bar has focus your
 * keys type into it (E, number keys etc. don't close the menu / swap items).
 */
public final class MenuSearch {
    private MenuSearch() {}

    private static final int H = 16;
    private static String query = "";
    private static EditBox box;
    private static AbstractContainerScreen<?> on;
    private static int found;
    private static String lastLogged = "";
    /** Set by a ghost click in the Crafting Menu: put into the search bar of the next search menu that opens. */
    private static String pending;
    private static long pendingAt;

    public static void searchFor(String text) {
        pending = text;
        pendingAt = System.currentTimeMillis();
    }

    /** The menu the query was typed in. */
    private static String queryTitle = "";
    /** The query came from a ghost-item click, not typing. */
    private static boolean fromClick;
    /** The search menu last drawn, and when: a new one with the same title right after it is a page flip. */
    private static String seenTitle = "";
    private static long seenAt;

    private static String clean(String s) {
        return s.replaceAll("\\p{Cf}", "").strip();
    }

    private static boolean wanted(AbstractContainerScreen<?> scr) {
        GuiHelpers g = GuiHelpers.active();
        if (g == null || !g.searchBar.get()) return false;
        String title = clean(scr.getTitle().getString());
        if (title.equalsIgnoreCase("Crafting Menu") || title.matches("(?i)^viewing .+ recipe$")) return false;
        try {
            return Pattern.compile(g.searchMenus.get()).matcher(title).find();
        } catch (Exception e) {
            return false;
        }
    }

    /** From SavedRecipes.onInit's hook (AbstractContainerScreenMixin init). */
    public static void onInit(AbstractContainerScreen<?> scr) {
        String title = clean(scr.getTitle().getString());
        if (title.matches("(?i).*(recipe|craft|book).*") && !title.equals(lastLogged)) {
            lastLogged = title;
            LoggerFactory.getLogger("Mining Master").info("GUI Helpers: menu \"{}\" opened, search bar {}", title, wanted(scr) ? "shown" : "not shown");
        }
        if (on != scr) box = null;
        on = scr;
        if (!wanted(scr)) { box = null; return; }
        var acc = (AbstractContainerScreenAccessor) scr;
        int left = acc.reachthrough$leftPos(), top = acc.reachthrough$topPos(), width = acc.reachthrough$imageWidth();
        int y = Math.max(2, top - H - 3);
        var inv = (com.sacdj.reachthrough.mixin.ScreenWidgetsInvoker) scr;
        inv.reachthrough$addRenderableWidget(new Frame(left, y, width, H));
        Font font = Minecraft.getInstance().font;
        EditBox b = new EditBox(font, left + 16, y + 4, width - 16 - 105, H - 4, Component.literal("Search"));
        b.setBordered(false);
        b.setMaxLength(64);
        SavedRecipes.colours();
        b.setTextColor(SavedRecipes.TEXT);
        b.setHint(Component.literal("Search…").withColor(SavedRecipes.HINT));
        // a page flip: the same menu drawn until a moment ago; otherwise the menu was closed / another one opened
        GuiHelpers gs = GuiHelpers.s();
        boolean flip = title.equals(seenTitle) && System.currentTimeMillis() - seenAt < 1000;
        boolean keepIt = flip ? gs.keepOnPageFlip.get() || gs.keepSearch.get()
            : fromClick ? gs.keepClickedSearch.get() && gs.keepSearch.get() : gs.keepSearch.get();
        if (!keepIt) { query = ""; fromClick = false; }
        queryTitle = title;
        // a ghost item was clicked in the Crafting Menu: search for it here
        if (pending != null && System.currentTimeMillis() - pendingAt < 10_000) {
            query = pending;
            fromClick = true;
            pending = null;
        }
        b.setValue(query);
        b.setResponder(s -> { query = s; fromClick = false; }); // typed: it's yours now
        inv.reachthrough$addRenderableWidget(b);
        box = b;
        if (gs.focusSearch.get() && !flip) { scr.setFocused(b); b.setFocused(true); }
    }

    /** True while the search bar has focus: AbstractContainerScreenMixin then gives it the key instead of the menu. */
    public static boolean typing(AbstractContainerScreen<?> scr) {
        return box != null && on == scr && box.isFocused() && box.canConsumeInput();
    }

    /** Key pressed in the menu while typing: the box gets it; Escape and Enter just stop typing. True = used. */
    public static boolean onKeyPressed(AbstractContainerScreen<?> scr, net.minecraft.client.input.KeyEvent event) {
        if (!typing(scr)) return false;
        int k = event.key();
        if (k == com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE || k == com.mojang.blaze3d.platform.InputConstants.KEY_RETURN) {
            box.setFocused(false);
            return true;
        }
        box.keyPressed(event);
        return true;
    }

    /** A click anywhere but the bar stops typing (so E / number keys work on the menu again). */
    public static void onMouseClicked(double x, double y) {
        if (box != null && box.isFocused() && !box.isMouseOver(x, y)) box.setFocused(false);
    }

    private static boolean matches(ItemStack st, String q) {
        if (st.getHoverName().getString().toLowerCase(Locale.ROOT).contains(q)) return true;
        if (!GuiHelpers.s().searchLore.get()) return false;
        ItemLore lore = st.get(DataComponents.LORE);
        if (lore != null) for (Component c : lore.lines()) if (c.getString().toLowerCase(Locale.ROOT).contains(q)) return true;
        return false;
    }

    private static String buttonsRegex;
    private static Pattern buttons;

    /** A menu button (next / previous page, back, close...) by its name: search-keep-buttons. */
    private static boolean button(ItemStack st) {
        String re = GuiHelpers.s().searchKeepButtons.get();
        if (!re.equals(buttonsRegex)) {
            buttonsRegex = re;
            try { buttons = re.isBlank() ? null : Pattern.compile(re); } catch (Exception e) { buttons = null; }
        }
        return buttons != null && buttons.matcher(clean(st.getHoverName().getString())).find();
    }

    private static boolean filler(ItemStack st) {
        return st.getHoverName().getString().isBlank();
    }

    /** From AbstractContainerScreenMixin after each slot is drawn: grey out what doesn't match. */
    public static void drawSlot(GuiGraphicsExtractor g, Slot slot) {
        Minecraft mc = Minecraft.getInstance();
        if (box == null || mc.player == null || mc.gui.screen() != on || query.isBlank()) return;
        if (slot.container == mc.player.getInventory() || !slot.hasItem()) return;
        ItemStack st = slot.getItem();
        SavedRecipes.colours();
        if (button(st)) {
            g.outline(slot.x - 1, slot.y - 1, 18, 18, SavedRecipes.GOLD); // page arrows etc.: never greyed out
        } else if (!filler(st) && matches(st, query.strip().toLowerCase(Locale.ROOT))) {
            g.outline(slot.x - 1, slot.y - 1, 18, 18, SavedRecipes.ACCENT);
        } else {
            g.fill(slot.x - 1, slot.y - 1, slot.x + 17, slot.y + 17, SavedRecipes.SEARCH_DIM);
        }
    }

    private static int count() {
        Minecraft mc = Minecraft.getInstance();
        if (on == null || mc.player == null || query.isBlank()) return -1;
        String q = query.strip().toLowerCase(Locale.ROOT);
        int n = 0;
        for (Slot s : on.getMenu().slots)
            if (s.container != mc.player.getInventory() && s.hasItem() && !filler(s.getItem()) && !button(s.getItem()) && matches(s.getItem(), q)) n++;
        return n;
    }

    /** The bar's background, icon and match count (drawn under the text box). */
    private static final class Frame extends AbstractWidget {
        Frame(int x, int y, int w, int h) {
            super(x, y, w, h, Component.empty());
        }

        private static final int KEEP_W = 28, CLEAR_W = 11, GEAR_W = 11;

        private int keepX() { return getX() + getWidth() - 3 - KEEP_W; }
        private int clearX() { return keepX() - 2 - CLEAR_W; }
        private int gearX() { return clearX() - 2 - GEAR_W; }

        private static void small(GuiGraphicsExtractor g, Font font, String s, int x, int y, int color) {
            g.pose().pushMatrix();
            g.pose().translate(x, y);
            g.pose().scale(0.75f, 0.75f);
            g.text(font, s, 0, 0, color, false);
            g.pose().popMatrix();
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
            Font font = Minecraft.getInstance().font;
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            SavedRecipes.colours();
            if (on != null) { seenTitle = clean(on.getTitle().getString()); seenAt = System.currentTimeMillis(); }
            boolean focus = box != null && box.isFocused();
            g.fill(x + 2, y + 2, x + w + 2, y + h + 2, 0x60000000);
            SavedRecipes.frame(g, x, y, w, h, SavedRecipes.BG, focus ? SavedRecipes.ACCENT : SavedRecipes.BORDER);
            g.fill(x + 1, y + 1, x + 3, y + h - 1, focus ? SavedRecipes.ACCENT : SavedRecipes.HEADER);
            boolean onIcon = mouseX >= x && mouseX < x + 15 && mouseY >= y && mouseY < y + h;
            g.text(font, "\u2315", x + 6, y + 4, focus ? SavedRecipes.TEXT : SavedRecipes.DIM, false);

            // keep: remember what was typed (keep-search)
            boolean keep = GuiHelpers.s().keepSearch.get();
            int kx = keepX();
            boolean onKeep = mouseX >= kx && mouseX < kx + KEEP_W && mouseY >= y && mouseY < y + h;
            int kc = keep ? SavedRecipes.GREEN : SavedRecipes.FAINT;
            g.fill(kx, y + 3, kx + KEEP_W, y + h - 3, SavedRecipes.alpha(kc, onKeep ? 0x60 : 0x30));
            g.outline(kx, y + 3, KEEP_W, h - 6, kc);
            small(g, font, keep ? "\u25CF keep" : "\u25CB keep", kx + 3, y + 6, keep ? SavedRecipes.TEXT : SavedRecipes.DIM);
            // clear
            boolean has = !query.isEmpty();
            int cx = clearX();
            boolean onClear = mouseX >= cx && mouseX < cx + CLEAR_W && mouseY >= y && mouseY < y + h;
            if (onClear && has) g.fill(cx, y + 3, cx + CLEAR_W, y + h - 3, SavedRecipes.alpha(SavedRecipes.RED, 0x40));
            g.text(font, "\u2715", cx + 2, y + 4, !has ? SavedRecipes.FAINT : onClear ? SavedRecipes.RED : SavedRecipes.DIM, false);
            // settings: opens GUI Helpers' settings (search bar options)
            int gx = gearX();
            boolean onGear = mouseX >= gx && mouseX < gx + GEAR_W && mouseY >= y && mouseY < y + h;
            if (onGear) g.fill(gx, y + 3, gx + GEAR_W, y + h - 3, SavedRecipes.alpha(SavedRecipes.ACCENT, 0x40));
            g.text(font, "\u2699", gx + 2, y + 4, onGear ? SavedRecipes.ACCENT : SavedRecipes.DIM, false);
            // what you can see + matches
            int tier = BrainTier.playerTier();
            found = count();
            String s = found < 0 ? BrainTier.tierLabel(tier) : found == 0 ? "none" : found + " found";
            int sw = (int) (font.width(s) * 0.75f);
            small(g, font, s, gx - 3 - sw, y + 6, found < 0 ? (tier > 0 ? SavedRecipes.GOLD : SavedRecipes.DIM) : found == 0 ? SavedRecipes.RED : SavedRecipes.GREEN);

            String tierInfo = "You see " + (tier >= BrainTier.ALL ? "ALL recipes (Neural Chip)" : "Tier " + tier + " recipes" + (tier > 0 ? " (" + BrainTier.playerSource() + ")" : ""))
                + ". Higher tiers are hidden: Tier 1 needs a Big Brain worn, Tier 2 a Crystallized Brain, all of them the Neural Chip in your accessory bag.";
            if (onKeep) g.setTooltipForNextFrame(Component.literal(keep ? "Remembering what you typed (click: forget it when the menu closes)" : "Not remembering what you typed (click: remember it)"), mouseX, mouseY);
            else if (onGear) g.setTooltipForNextFrame(Component.literal("Search bar settings (GUI Helpers)"), mouseX, mouseY);
            else if (onClear) g.setTooltipForNextFrame(Component.literal("Clear the search"), mouseX, mouseY);
            else if (onIcon || (mouseX >= gx - 3 - sw && mouseX < gx && mouseY >= y && mouseY < y + h)) g.setTooltipForNextFrame(Component.literal(tierInfo), mouseX, mouseY);
        }

        /**
         * Only the keep / clear buttons count as "under the mouse": the screen gives a click to the first widget under
         * it, and this frame is added before the text box it surrounds, so it would take every click on the box and
         * the box could never be clicked to type in.
         */
        @Override
        public boolean isMouseOver(double mx, double my) {
            if (my < getY() || my >= getY() + getHeight()) return false;
            return (mx >= keepX() && mx < keepX() + KEEP_W) || (mx >= clearX() && mx < clearX() + CLEAR_W) || (mx >= gearX() && mx < gearX() + GEAR_W);
        }

        @Override
        public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick) {
            double mx = event.x(), my = event.y();
            if (event.button() != com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT || my < getY() || my >= getY() + getHeight()) return false;
            if (mx >= keepX() && mx < keepX() + KEEP_W) {
                GuiHelpers.s().keepSearch.set(!GuiHelpers.s().keepSearch.get());
                playDownSound(Minecraft.getInstance().getSoundManager());
                return true;
            }
            if (mx >= gearX() && mx < gearX() + GEAR_W) {
                playDownSound(Minecraft.getInstance().getSoundManager());
                GuiHelpers gh = meteordevelopment.meteorclient.systems.modules.Modules.get().get(GuiHelpers.class);
                if (gh != null) Minecraft.getInstance().gui.setScreen(meteordevelopment.meteorclient.gui.GuiThemes.get().moduleScreen(gh));
                return true;
            }
            if (mx >= clearX() && mx < clearX() + CLEAR_W) {
                if (box != null) box.setValue("");
                query = "";
                fromClick = false;
                playDownSound(Minecraft.getInstance().getSoundManager());
                return true;
            }
            return false;
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput out) {}
    }
}
