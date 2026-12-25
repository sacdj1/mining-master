package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.mixin.AbstractContainerScreenAccessor;
import meteordevelopment.meteorclient.events.world.TickEvent;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Crafting Helper (GUI Helpers). Opening a "Viewing X Recipe" menu saves that recipe (auto-save-viewed); the menu also
 * gets a Save / Remove card. The Crafting Menu gets a recipe panel: each saved recipe with its icon; the star (or a
 * right-click) pins it to the top so it's never auto-removed, the cross removes it, the wheel or arrows scroll.
 * The picked recipe shows see-through ghosts in the empty grid slots, wrong items turn red, and the panel lists its
 * ingredients as have / need and how many times you can craft it.
 *
 * Right-click and hold on the panel or the Save card to drag it somewhere else (remembered, relative to the menu);
 * middle-click puts it back. Recipes and positions are saved to mining-master/saved-recipes.nbt.
 *
 * Both are real screen widgets added when the menu opens (AbstractContainerScreenMixin, init), so clicks go through
 * the game's own widget handling; they just draw themselves.
 */
public final class SavedRecipes {
    static final SavedRecipes INSTANCE = new SavedRecipes();

    private final Minecraft mc = Minecraft.getInstance();

    private static final Logger LOG = LoggerFactory.getLogger("Mining Master");
    /** Grid slots (3x3) and the output slot, the same in the recipe view and the Crafting Menu. */
    private static final int[] GRID = {11, 12, 13, 20, 21, 22, 29, 30, 31};
    private static final int OUTPUT = 24;
    private static final Pattern VIEWING = Pattern.compile("(?i)^viewing (.+) recipe$");
    private static final Path FILE = FabricLoader.getInstance().getGameDir().resolve("mining-master").resolve("saved-recipes.nbt");
    /** The slot background colour, laid over a ghost item to make it look see-through. */
    private static final int SLOT_BG = 0x8B8B8B;

    // the look
    // the look: refreshed from GUI Helpers' Colours settings before each draw (colours())
    static int BG = 0xE0141821, BG_HOVER = 0x40FFFFFF, BG_SEL = 0x553A8DFF, BG_HOVER_CARD = 0xF0222838;
    static int BORDER = 0xFF2B3345, ACCENT = 0xFF5AA9FF, HEADER = 0xFF2C5C9E, HEADER_END = 0xFF1C2A44;
    static int GOLD = 0xFFFFC857, RED = 0xFFFF5A5A, GREEN = 0xFF6BE675, TEXT = 0xFFF0F3FA, DIM = 0xFF9AA3B5;
    static int FAINT = 0x804A5165, HINT = 0xFF6C7488, WRONG = 0x80FF3030, SEARCH_DIM = 0xD0101218;

    static int alpha(int c, int a) {
        return (a << 24) | (c & 0xFFFFFF);
    }

    static int darker(int c, double f) {
        int r = (int) (((c >> 16) & 255) * f), gg = (int) (((c >> 8) & 255) * f), b = (int) ((c & 255) * f);
        return (c & 0xFF000000) | (r << 16) | (gg << 8) | b;
    }

    static int lighter(int c, double f) {
        int r = ((c >> 16) & 255), gg = ((c >> 8) & 255), b = (c & 255);
        r += (int) ((255 - r) * f); gg += (int) ((255 - gg) * f); b += (int) ((255 - b) * f);
        return (c & 0xFF000000) | (r << 16) | (gg << 8) | b;
    }

    /** Reads the Colours settings (cheap; called at the start of each draw). */
    static void colours() {
        GuiHelpers gh = GuiHelpers.s();
        if (gh == null) return;
        BG = gh.colBackground.get().getPacked();
        BORDER = gh.colBorder.get().getPacked();
        ACCENT = gh.colAccent.get().getPacked();
        HEADER = gh.colHeader.get().getPacked();
        TEXT = gh.colText.get().getPacked();
        DIM = gh.colDimText.get().getPacked();
        GOLD = gh.colFavourite.get().getPacked();
        RED = gh.colRemove.get().getPacked();
        GREEN = gh.colGood.get().getPacked();
        WRONG = gh.colWrongItem.get().getPacked();
        SEARCH_DIM = gh.colSearchDim.get().getPacked();
        HEADER_END = darker(HEADER, 0.6);
        BG_SEL = alpha(ACCENT, 0x55);
        BG_HOVER = alpha(TEXT, 0x30);
        BG_HOVER_CARD = alpha(lighter(BG, 0.08), Math.min(255, ((BG >>> 24) & 255) + 0x10));
        FAINT = alpha(DIM, 0x70);
        HINT = alpha(DIM, 0xB0);
    }
    private static final int PANEL_W = 150, HEADER_H = 16, ROW_H = 20, FOOT_H = 12, ING_ROW = 18;
    private static final int BTN_W = 124, BTN_H = 22;
    private static final int UNSET = Integer.MIN_VALUE;

    private static final class Saved {
        final String name;
        final ItemStack output;
        final ItemStack[] grid;
        boolean pinned;

        Saved(String name, ItemStack output, ItemStack[] grid, boolean pinned) {
            this.name = name;
            this.output = output;
            // the recipe menu fills empty cells with a blank pane (no name, tooltip hidden): that's not an ingredient
            for (int i = 0; i < grid.length; i++) if (filler(grid[i])) grid[i] = ItemStack.EMPTY;
            this.grid = grid;
            this.pinned = pinned;
        }
    }

    /** A menu's background piece: nothing, or a nameless item with its tooltip hidden (DF's glass panes). */
    public static boolean filler(ItemStack st) {
        if (st == null || st.isEmpty()) return true;
        var td = st.get(net.minecraft.core.component.DataComponents.TOOLTIP_DISPLAY);
        if (td != null && td.hideTooltip()) return true;
        return st.getHoverName().getString().isBlank() && st.getItem().toString().contains("glass_pane");
    }

    private final List<Saved> saved = new ArrayList<>();
    private boolean loaded;
    /** The picked recipe, by name (null = none). */
    private String selected;
    private int scroll;
    /** What the open recipe view looked like when last auto-saved (so it's saved once, and again only if it changes). */
    private String lastSignature = "";
    private Screen shownOn;
    /** shownOn was a Recipes book: flipping its pages keeps the panel's scroll. */
    private boolean shownOnBook;
    /** Where the panel / save card sit, relative to the menu's top-left corner (UNSET = the default spot). */
    private int panelDx = UNSET, panelDy = UNSET, btnDx = UNSET, btnDy = UNSET;

    private SavedRecipes() {}

    private static SavedRecipes get() {
        GuiHelpers g = GuiHelpers.active();
        return g != null && g.craftingHelper.get() ? INSTANCE : null;
    }

    private static String clean(String s) {
        return s.replaceAll("\\p{Cf}", "").strip();
    }

    private static Slot slot(AbstractContainerScreen<?> scr, int index) {
        var slots = scr.getMenu().slots;
        if (index >= slots.size()) return null;
        Slot s = slots.get(index);
        return s.container == Minecraft.getInstance().player.getInventory() ? null : s;
    }

    private int find(String name) {
        if (name == null) return -1;
        for (int i = 0; i < saved.size(); i++) if (saved.get(i).name.equalsIgnoreCase(name)) return i;
        return -1;
    }

    private Saved selectedRecipe() {
        int i = find(selected);
        return i < 0 || !atStation(saved.get(i).name) ? null : saved.get(i);
    }

    private static boolean isCraftMenu(Screen scr) {
        return clean(scr.getTitle().getString()).equalsIgnoreCase("Crafting Menu");
    }

    private static final Pattern BOOK = Pattern.compile("(?i)^recipes?$|recipe book|crafting book");

    /** The recipe tier a saved recipe needs (-1 = not known). */
    private static int tier(Saved s) {
        return BrainTier.recipeTier(s.name);
    }

    /** Your helmet / chip doesn't unlock it: it can be looked at, not crafted. */
    private static boolean locked(Saved s) {
        return tier(s) > BrainTier.playerTier();
    }

    private static boolean locked(String name) {
        return BrainTier.recipeTier(name) > BrainTier.playerTier();
    }

    private static String lockText(int tier) {
        return "Can't craft: needs " + BrainTier.unlockName(tier) + (tier >= 3 ? " in your accessory bag" : " worn");
    }

    /** The recipes the panel lists (locked ones left out unless show-locked). */
    /** The recipe shows at this station: always, with per-station off. */
    private static boolean atStation(String name) {
        return !GuiHelpers.s().perStation.get() || com.sacdj.reachthrough.Stations.here(name);
    }

    private List<Saved> listed() {
        // Only this station's recipes (the crafting table and the Smoothie Maker open the same menu).
        List<Saved> out = new ArrayList<>();
        for (Saved s : saved) if (atStation(s.name) && (GuiHelpers.s().showLocked.get() || !locked(s))) out.add(s);
        return out;
    }

    // ---- screen hooks

    /** From AbstractContainerScreenMixin, after a menu screen's init (opened or resized). */
    public static void onInit(AbstractContainerScreen<?> scr) {
        com.sacdj.reachthrough.Stations.tick(); // which station this Crafting Menu is, before the panel picks a recipe
        Draggable.reset(scr);
        String title = clean(scr.getTitle().getString());
        Matcher v = VIEWING.matcher(title);
        boolean view = v.matches(), craft = title.equalsIgnoreCase("Crafting Menu"), book = !view && !craft && BOOK.matcher(title).find();
        if (!view && !craft && !book) return;
        SavedRecipes m = get();
        if (m == null) return;
        m.load();
        var inv = (com.sacdj.reachthrough.mixin.ScreenWidgetsInvoker) scr;
        var acc = (AbstractContainerScreenAccessor) scr;
        int left = acc.reachthrough$leftPos(), top = acc.reachthrough$topPos(), width = acc.reachthrough$imageWidth();
        if (view) {
            String name = v.group(1).strip();
            int dx = m.btnDx == UNSET ? width + 6 : m.btnDx, dy = m.btnDy == UNSET ? 0 : m.btnDy;
            FancyButton b = new FancyButton(scr, left, top, dx, dy, BTN_W, BTN_H,
                () -> m.find(name) >= 0 ? "✔ Saved" : "★ Save recipe",
                () -> locked(name) ? lockText(BrainTier.recipeTier(name))
                    : m.find(name) >= 0 ? (m.saved.get(m.find(name)).pinned ? "favourite \u2022 click to remove" : "click to remove") : "shows in the Crafting Menu",
                () -> locked(name) ? RED : m.find(name) >= 0 ? GREEN : ACCENT,
                () -> m.toggleSave(scr, name),
                (nx, ny) -> { m.btnDx = nx; m.btnDy = ny; m.save(); },
                () -> { m.btnDx = UNSET; m.btnDy = UNSET; m.save(); return new int[]{width + 6, 0}; });
            inv.reachthrough$addRenderableWidget(b);
            return;
        }
        if (m.shownOn != scr) {
            if (!(book && m.shownOnBook)) m.scroll = 0;
            if (GuiHelpers.s().autoShow.get() && m.selectedRecipe() == null && !m.listed().isEmpty()) m.selected = m.listed().get(0).name;
        }
        m.shownOn = scr;
        m.shownOnBook = book;
        inv.reachthrough$addRenderableWidget(new RecipePanel(m, scr, left, top, width, book));
    }

    /** From AbstractContainerScreenMixin mouseDragged / mouseReleased: the panel / Save card drag. */
    public static boolean onMouseDragged(AbstractContainerScreen<?> scr, MouseButtonEvent event) {
        return Draggable.onMouseDragged(scr, event);
    }

    public static boolean onMouseReleased(AbstractContainerScreen<?> scr, MouseButtonEvent event) {
        return Draggable.onMouseReleased(scr, event);
    }

    /** Container screens hand the wheel only to the hovered slot, never to their widgets: give it to our panels first. */
    public static boolean onMouseScrolled(AbstractContainerScreen<?> scr, double mx, double my, double h, double v) {
        for (var c : scr.children()) if (c instanceof Draggable d && d.visible && d.isMouseOver(mx, my) && d.mouseScrolled(mx, my, h, v)) return true;
        return false;
    }

    // ---- auto-save while a recipe view is open

    void onTick(TickEvent.Post event) {
        fillTick();
        if (!GuiHelpers.s().autoSave.get() || mc.player == null || !(mc.gui.screen() instanceof AbstractContainerScreen<?> scr)) return;
        Matcher v = VIEWING.matcher(clean(scr.getTitle().getString()));
        if (!v.matches()) return;
        Slot out = slot(scr, OUTPUT);
        if (out == null || !out.hasItem()) return;
        StringBuilder sig = new StringBuilder(v.group(1)).append('|').append(out.getItem().getHoverName().getString());
        boolean any = false;
        for (int idx : GRID) {
            Slot sl = slot(scr, idx);
            ItemStack st = sl == null ? ItemStack.EMPTY : sl.getItem();
            any |= !st.isEmpty();
            sig.append('|').append(st.isEmpty() ? "" : st.getCount() + "x" + st.getHoverName().getString());
        }
        if (!any || sig.toString().equals(lastSignature)) return;
        lastSignature = sig.toString();
        load();
        store(scr, v.group(1).strip(), true);
    }

    // ---- ghosts (called from extractLabels: (0,0) = the menu's top-left corner)

    public static void draw(GuiGraphicsExtractor g, Font font, AbstractContainerScreen<?> scr, int left, int top, int imageWidth, int mouseX, int mouseY) {
        SavedRecipes m = get();
        if (m == null || Minecraft.getInstance().player == null || !isCraftMenu(scr)) return;
        m.load();
        Saved s = m.selectedRecipe();
        if (s == null) return;
        colours();
        Slot outSlot = slot(scr, OUTPUT);
        if (outSlot != null && GuiHelpers.s().showCraftCount.get()) {
            int c = crafts(ingredients(s, m.have(scr)));
            String ct = countText(c);
            int tw = font.width(ct), tx = outSlot.x + 8 - tw / 2, ty = outSlot.y + 19;
            g.fill(tx - 3, ty - 2, tx + tw + 2, ty + 9, alpha(BG, 0xE0));
            g.outline(tx - 3, ty - 2, tw + 5, 11, locked(s) ? RED : c > 0 ? GREEN : BORDER);
            g.text(font, ct, tx, ty, locked(s) ? RED : c > 0 ? GREEN : DIM, false);
        }
        Slot first = slot(scr, GRID[0]);
        if (first != null && locked(s)) {
            String warn = "\u26A0 " + lockText(tier(s));
            int wx = first.x - 1, wy = first.y - 11;
            g.fill(wx - 2, wy - 2, wx + font.width(warn) + 2, wy + 9, alpha(BG, 0xE0));
            g.text(font, warn, wx, wy, RED, false);
        }
        int cover = (int) Math.round(255 * (1 - GuiHelpers.s().ghostOpacity.get() / 100.0));
        for (int i = 0; i < GRID.length; i++) {
            Slot sl = slot(scr, GRID[i]);
            if (sl == null) continue;
            ItemStack want = s.grid[i];
            if (sl.hasItem()) {
                if (!GuiHelpers.s().wrongRed.get()) continue;
                boolean wrong = want.isEmpty() || !sl.getItem().getHoverName().getString().equals(want.getHoverName().getString());
                if (wrong) g.fill(sl.x, sl.y, sl.x + 16, sl.y + 16, WRONG);
                else if (sl.getItem().getCount() < want.getCount())
                    g.fill(sl.x, sl.y + 14, sl.x + 16, sl.y + 16, alpha(GOLD, 0xC0)); // right item, not enough of it
            } else if (!want.isEmpty() && GuiHelpers.s().ghosts.get()) {
                g.item(want, sl.x, sl.y);
                if (want.getCount() > 1) g.itemDecorations(font, want, sl.x, sl.y);
                if (cover > 0) g.fill(sl.x, sl.y, sl.x + 16, sl.y + 16, (cover << 24) | SLOT_BG);
                // hovering the empty slot: the ghost item's own tooltip (name + lore) and / or the click hint;
                // mouse is in screen coords here (extractLabels gets the raw mouse position)
                GuiHelpers gh = GuiHelpers.s();
                boolean hint = gh.ghostClickRecipe.get();
                boolean full = gh.ghostTooltips.get(), hintOnly = !full && hint && gh.ghostClickHintAlways.get();
                if ((full || hintOnly) && Minecraft.getInstance().player.containerMenu.getCarried().isEmpty()
                    && mouseX >= left + sl.x && mouseX < left + sl.x + 16 && mouseY >= top + sl.y && mouseY < top + sl.y + 16) {
                    List<Component> lines = new ArrayList<>();
                    if (full) lines.addAll(Screen.getTooltipFromItem(Minecraft.getInstance(), want));
                    else lines.add(want.getHoverName());
                    if (hint) lines.add(Component.literal("\u00BB Click: find its recipe").withColor(ACCENT));
                    g.setComponentTooltipForNextFrame(font, lines, mouseX, mouseY);
                }
            }
        }
    }

    // ---- click a ghost: open the Recipes menu and search for it

    /** From AbstractContainerScreenMixin mouseClicked (HEAD). True = it was a ghost click (the menu doesn't get it). */
    public static boolean onGhostClick(AbstractContainerScreen<?> scr, Slot hovered, MouseButtonEvent event) {
        SavedRecipes m = get();
        Minecraft mc = Minecraft.getInstance();
        if (m == null || mc.player == null || mc.gameMode == null || hovered == null) return false;
        GuiHelpers gh = GuiHelpers.s();
        // taking the result out of the Crafting Menu = crafted it: stop showing it (hide-once-crafted)
        if (gh.hideOnceCrafted.get() && isCraftMenu(scr) && hovered == slot(scr, OUTPUT) && hovered.hasItem()) {
            Saved done = m.selectedRecipe();
            if (done != null && clean(hovered.getItem().getHoverName().getString()).equalsIgnoreCase(clean(done.output.getHoverName().getString()))) {
                m.selected = null;
                LOG.info("Crafting Helper: crafted {}, no longer showing it", done.name);
                gh.info("Crafted %s: stopped showing it in the grid.", done.name);
            }
            return false; // the click still goes to the menu
        }
        if (!gh.ghosts.get() || !gh.ghostClickRecipe.get() || event.button() != Draggable.LEFT) return false;
        if (!isCraftMenu(scr) || hovered.hasItem() || !scr.getMenu().getCarried().isEmpty()) return false;
        Saved s = m.selectedRecipe();
        if (s == null) return false;
        ItemStack want = ItemStack.EMPTY;
        for (int i = 0; i < GRID.length; i++) if (slot(scr, GRID[i]) == hovered) want = s.grid[i];
        if (want.isEmpty()) return false;
        // DF's "Recipes" button (a knowledge book in the Crafting Menu), found by name
        Slot book = null;
        for (Slot sl : scr.getMenu().slots)
            if (sl.container != mc.player.getInventory() && sl.hasItem() && clean(sl.getItem().getHoverName().getString()).equalsIgnoreCase("Recipes")) { book = sl; break; }
        if (book == null) {
            gh.warning("Couldn't find the Recipes button in this menu.");
            return true;
        }
        String name = clean(want.getHoverName().getString());
        MenuSearch.searchFor(name);
        // container button 0 = a left click (what the screen itself sends for the left mouse button)
        mc.gameMode.handleContainerInput(scr.getMenu().containerId, book.index, 0, net.minecraft.world.inventory.ContainerInput.PICKUP, mc.player);
        LOG.info("Crafting Helper: ghost {} clicked, opening Recipes to search for it", name);
        return true;
    }

    // ---- fill the grid with the picked recipe

    /** Filling in progress: crafts per slot (0 = clear the grid), the recipe, the menu it runs in. */
    private int fillCrafts = -1;
    private Saved fillRecipe;
    private AbstractContainerScreen<?> fillOn;
    private int fillClicks;

    private boolean filling() {
        return fillCrafts >= 0;
    }

    private void stopFill(String why) {
        if (!filling()) return;
        fillCrafts = -1;
        fillRecipe = null;
        fillOn = null;
        if (why != null) LOG.info("Crafting Helper: fill stopped ({})", why);
    }

    private static String nameOf(ItemStack st) {
        return st.getHoverName().getString();
    }

    private List<Slot> invSlots(AbstractContainerScreen<?> scr) {
        List<Slot> out = new ArrayList<>();
        for (Slot sl : scr.getMenu().slots) if (sl.container == mc.player.getInventory()) out.add(sl);
        return out;
    }

    /** How many crafts' worth of the recipe your inventory plus the grid hold, capped by what fits in a slot. */
    private int maxFill(AbstractContainerScreen<?> scr, Saved s) {
        Map<String, Integer> have = new LinkedHashMap<>();
        for (Slot sl : invSlots(scr)) if (sl.hasItem()) have.merge(nameOf(sl.getItem()), sl.getItem().getCount(), Integer::sum);
        for (int idx : GRID) { Slot sl = slot(scr, idx); if (sl != null && sl.hasItem()) have.merge(nameOf(sl.getItem()), sl.getItem().getCount(), Integer::sum); }
        ItemStack held = scr.getMenu().getCarried(); // on the cursor: fillStep puts it in first
        if (!held.isEmpty()) have.merge(nameOf(held), held.getCount(), Integer::sum);
        int k = Integer.MAX_VALUE;
        Map<String, Integer> per = new LinkedHashMap<>();
        for (ItemStack st : s.grid) {
            if (st.isEmpty()) continue;
            per.merge(nameOf(st), st.getCount(), Integer::sum);
            k = Math.min(k, Math.max(1, st.getMaxStackSize()) / Math.max(1, st.getCount()));
        }
        if (per.isEmpty()) return 0;
        for (var e : per.entrySet()) k = Math.min(k, have.getOrDefault(e.getKey(), 0) / e.getValue());
        return k;
    }

    /** " (missing 2 Netherite Ingot, 3 in backpacks)" for one craft of the recipe, or "". */
    private String missingText(AbstractContainerScreen<?> scr, Saved s) {
        Map<String, Integer> have = new LinkedHashMap<>();
        for (Slot sl : invSlots(scr)) if (sl.hasItem()) have.merge(nameOf(sl.getItem()), sl.getItem().getCount(), Integer::sum);
        for (int idx : GRID) { Slot sl = slot(scr, idx); if (sl != null && sl.hasItem()) have.merge(nameOf(sl.getItem()), sl.getItem().getCount(), Integer::sum); }
        ItemStack held = scr.getMenu().getCarried();
        if (!held.isEmpty()) have.merge(nameOf(held), held.getCount(), Integer::sum);
        Map<String, Integer> per = new LinkedHashMap<>();
        for (ItemStack st : s.grid) if (!st.isEmpty()) per.merge(nameOf(st), st.getCount(), Integer::sum);
        Map<String, Integer> packs = com.sacdj.reachthrough.Backpacks.carriedCounts();
        List<String> parts = new ArrayList<>();
        for (var e : per.entrySet()) {
            int short_ = e.getValue() - have.getOrDefault(e.getKey(), 0);
            if (short_ <= 0) continue;
            int inPacks = packs.getOrDefault(e.getKey(), 0);
            parts.add(short_ + " " + e.getKey() + (inPacks > 0 ? " (" + inPacks + " in backpacks: take them out)" : ""));
        }
        return parts.isEmpty() ? "" : " (missing " + String.join(", ", parts) + ")";
    }

    /** Start filling (crafts > 0; Integer.MAX_VALUE = as many as you have) or clearing (crafts = 0). */
    void startFill(AbstractContainerScreen<?> scr, int crafts) {
        GuiHelpers gh = GuiHelpers.s();
        Saved s = selectedRecipe();
        if (crafts > 0) {
            if (s == null) return;
            if (locked(s)) { gh.warning(lockText(tier(s)) + "."); return; }
            int max = maxFill(scr, s);
            if (max <= 0) {
                String missing = missingText(scr, s);
                if (!gh.fillPartial.get()) { gh.warning("Not enough items in your inventory for %s%s.", s.name, missing); return; }
                gh.warning("Not enough for one %s%s: putting in what you have.", s.name, missing);
                max = 1;
                crafts = 1;
            }
            if (crafts > max) {
                if (crafts != Integer.MAX_VALUE) gh.info("Only enough for %d craft%s of %s.", max, max == 1 ? "" : "s", s.name);
                crafts = max;
            }
        }
        fillCrafts = crafts;
        fillRecipe = s;
        fillOn = scr;
        fillClicks = 0;
        LOG.info("Crafting Helper: {} {}", crafts == 0 ? "clearing the grid" : "filling " + crafts + "x", s == null ? "" : s.name);
    }

    private void click(AbstractContainerScreen<?> scr, Slot sl, int button, net.minecraft.world.inventory.ContainerInput type) {
        mc.gameMode.handleContainerInput(scr.getMenu().containerId, sl.index, button, type, mc.player);
        fillClicks++;
    }

    /** Each tick: the next few clicks, worked out from what the menu holds right now (so a server correction can't derail it). */
    private void fillTick() {
        if (!filling()) return;
        if (mc.player == null || mc.gameMode == null || mc.gui.screen() != fillOn) { stopFill("menu closed"); return; }
        AbstractContainerScreen<?> scr = fillOn;
        int per = GuiHelpers.s().fillSpeed.get();
        for (int n = 0; n < per && filling(); n++) {
            if (fillClicks > 800) { GuiHelpers.s().warning("Filling the grid stopped: the menu isn't taking the items."); stopFill("too many clicks"); return; }
            if (!fillStep(scr)) {
                if (fillCrafts > 0) LOG.info("Crafting Helper: grid filled ({} clicks)", fillClicks);
                stopFill(null);
            }
        }
    }

    /** One click towards the goal; false = nothing left to do. */
    private boolean fillStep(AbstractContainerScreen<?> scr) {
        var PICKUP = net.minecraft.world.inventory.ContainerInput.PICKUP;
        ItemStack carried = scr.getMenu().getCarried();
        // what each grid slot should end up holding
        String[] want = new String[GRID.length];
        int[] target = new int[GRID.length];
        for (int i = 0; i < GRID.length; i++) {
            ItemStack w = fillCrafts > 0 && fillRecipe != null ? fillRecipe.grid[i] : ItemStack.EMPTY;
            want[i] = w.isEmpty() ? null : nameOf(w);
            target[i] = w.isEmpty() ? 0 : w.getCount() * fillCrafts;
        }
        if (!carried.isEmpty()) {
            // put what's held where it's still missing, else back into the inventory
            for (int i = 0; i < GRID.length; i++) {
                Slot sl = slot(scr, GRID[i]);
                if (sl == null || want[i] == null || !want[i].equals(nameOf(carried))) continue;
                int has = sl.hasItem() ? sl.getItem().getCount() : 0;
                if (sl.hasItem() && !nameOf(sl.getItem()).equals(want[i])) continue;
                int missing = target[i] - has;
                if (missing <= 0) continue;
                click(scr, sl, carried.getCount() <= missing ? 0 : 1, PICKUP); // all of it, or one at a time
                return true;
            }
            Slot back = null;
            for (Slot sl : invSlots(scr)) {
                if (sl.hasItem() && ItemStack.isSameItemSameComponents(sl.getItem(), carried) && sl.getItem().getCount() < sl.getItem().getMaxStackSize()) { back = sl; break; }
            }
            if (back == null) for (Slot sl : invSlots(scr)) if (!sl.hasItem()) { back = sl; break; }
            if (back == null) { GuiHelpers.s().warning("No room in your inventory to put items back."); stopFill("inventory full"); return false; }
            click(scr, back, 0, PICKUP);
            return true;
        }
        for (int i = 0; i < GRID.length; i++) {
            Slot sl = slot(scr, GRID[i]);
            if (sl == null) continue;
            ItemStack st = sl.getItem();
            // wrong item, or too many: back to the inventory
            if (!st.isEmpty() && (want[i] == null || !nameOf(st).equals(want[i]) || st.getCount() > target[i])) {
                click(scr, sl, 0, net.minecraft.world.inventory.ContainerInput.QUICK_MOVE);
                return true;
            }
        }
        for (int i = 0; i < GRID.length; i++) {
            Slot sl = slot(scr, GRID[i]);
            if (sl == null || want[i] == null) continue;
            int has = sl.hasItem() ? sl.getItem().getCount() : 0;
            if (has >= target[i]) continue;
            // pick up the smallest stack of it, so fewer items need placing one by one
            Slot src = null;
            for (Slot in : invSlots(scr))
                if (in.hasItem() && nameOf(in.getItem()).equals(want[i]) && (src == null || in.getItem().getCount() < src.getItem().getCount())) src = in;
            if (src == null) continue; // ran out: leave this slot short
            click(scr, src, 0, PICKUP);
            return true;
        }
        return false;
    }

    // ---- ingredients

    private record Need(ItemStack icon, String name, int need, int have) {}

    /** Item name -> how many you have: inventory, the crafting grid (in the Crafting Menu) and your backpacks. */
    private Map<String, Integer> have(AbstractContainerScreen<?> scr) {
        Map<String, Integer> have = new LinkedHashMap<>();
        if (mc.player == null) return have;
        var inv = mc.player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (!st.isEmpty()) have.merge(st.getHoverName().getString(), st.getCount(), Integer::sum);
        }
        if (scr != null && isCraftMenu(scr)) for (int idx : GRID) {
            Slot sl = slot(scr, idx);
            if (sl != null && sl.hasItem()) have.merge(sl.getItem().getHoverName().getString(), sl.getItem().getCount(), Integer::sum);
        }
        if (GuiHelpers.s().craftFromBackpacks.get())
            com.sacdj.reachthrough.Backpacks.carriedCounts().forEach((k, v) -> have.merge(k, v, Integer::sum));
        return have;
    }

    private static List<Need> ingredients(Saved s, Map<String, Integer> have) {
        Map<String, int[]> need = new LinkedHashMap<>();
        Map<String, ItemStack> icon = new LinkedHashMap<>();
        for (ItemStack st : s.grid) {
            if (st.isEmpty()) continue;
            String n = st.getHoverName().getString();
            need.computeIfAbsent(n, k -> new int[1])[0] += st.getCount();
            icon.putIfAbsent(n, st);
        }
        List<Need> out = new ArrayList<>();
        for (var e : need.entrySet()) out.add(new Need(icon.get(e.getKey()), e.getKey(), e.getValue()[0], have.getOrDefault(e.getKey(), 0)));
        return out;
    }

    /** How many times you could craft it with what you have (0 if anything's missing). */
    private static int crafts(List<Need> needs) {
        if (needs.isEmpty()) return 0;
        int c = Integer.MAX_VALUE;
        for (Need n : needs) c = Math.min(c, n.have() / Math.max(1, n.need()));
        return c;
    }

    private static String backpackNote() {
        if (!GuiHelpers.s().craftFromBackpacks.get() || !GuiHelpers.s().readBackpacks.get()) return "";
        int unknown = com.sacdj.reachthrough.Backpacks.unknownCarried();
        return unknown > 0 ? " (backpacks counted; open " + unknown + " backpack" + (unknown == 1 ? "" : "s") + " once so its items are known)" : " (backpacks counted)";
    }

    private static String countText(int c) {
        return c >= 10000 ? "\u00D7" + (c / 1000) + "k" : "\u00D7" + c;
    }

    // ---- saving

    private void toggleSave(AbstractContainerScreen<?> scr, String name) {
        int at = find(name);
        if (at >= 0) {
            saved.remove(at);
            if (name.equalsIgnoreCase(selected)) selected = null;
            save();
            return;
        }
        if (!store(scr, name, false)) GuiHelpers.s().warning("The recipe hasn't loaded yet, try again in a moment.");
    }

    private void remove(Saved s) {
        saved.remove(s);
        if (s.name.equalsIgnoreCase(selected)) selected = null;
        save();
    }

    private void togglePin(Saved s) {
        s.pinned = !s.pinned;
        sortPinned();
        save();
    }

    /** Pinned recipes first, each part keeping its order. */
    private void sortPinned() {
        List<Saved> pins = new ArrayList<>(), rest = new ArrayList<>();
        for (Saved s : saved) (s.pinned ? pins : rest).add(s);
        saved.clear();
        saved.addAll(pins);
        saved.addAll(rest);
    }

    /**
     * From Recipes.tick, once a "Viewing X Recipe" menu has filled in: a saved copy of that recipe whose grid or output
     * no longer matches what the menu shows (the plot changed the recipe) is replaced in place, so the ghosts,
     * ingredients, craft counts and grid filling follow the new recipe. Its spot in the list and its star stay.
     */
    public static void recipeViewed(AbstractContainerScreen<?> scr, String name) {
        SavedRecipes m = get();
        if (m == null) return;
        m.load();
        int at = m.find(name);
        if (at < 0) return;
        Saved old = m.saved.get(at);
        ItemStack[] grid = new ItemStack[9];
        for (int i = 0; i < GRID.length; i++) {
            Slot sl = slot(scr, GRID[i]);
            grid[i] = sl != null && sl.hasItem() ? sl.getItem().copy() : ItemStack.EMPTY;
        }
        Slot out = slot(scr, OUTPUT);
        if (out == null || !out.hasItem()) return;
        Saved now = new Saved(old.name, out.getItem().copy(), grid, old.pinned);
        boolean same = cell(now.output).equals(cell(old.output));
        for (int i = 0; i < 9 && same; i++) same = cell(now.grid[i]).equals(cell(old.grid[i]));
        if (same) return;
        m.saved.set(at, now);
        m.save();
        LOG.info("Crafting Helper: saved recipe {} changed in game, updated", name);
        GuiHelpers gh = GuiHelpers.active();
        if (gh != null) gh.info("Recipe for %s changed: your saved copy is updated.", name);
    }

    /** A grid cell as name and count, for comparing recipes. */
    private static String cell(ItemStack st) {
        return st == null || st.isEmpty() ? "" : st.getHoverName().getString().strip() + "*" + st.getCount();
    }

    /** Puts the open recipe at the top of the unpinned recipes (replacing an older copy). False if it hasn't loaded yet. */
    private boolean store(AbstractContainerScreen<?> scr, String name, boolean auto) {
        ItemStack[] grid = new ItemStack[9];
        for (int i = 0; i < GRID.length; i++) {
            Slot sl = slot(scr, GRID[i]);
            grid[i] = sl != null && sl.hasItem() ? sl.getItem().copy() : ItemStack.EMPTY;
        }
        Slot out = slot(scr, OUTPUT);
        if (out == null || !out.hasItem()) return false;
        int at = find(name);
        boolean pinned = at >= 0 && saved.get(at).pinned;
        if (at >= 0) saved.remove(at);
        Saved s = new Saved(name, out.getItem().copy(), grid, pinned);
        if (pinned) saved.add(Math.min(at, saved.size()), s);
        else {
            int firstUnpinned = 0;
            while (firstUnpinned < saved.size() && saved.get(firstUnpinned).pinned) firstUnpinned++;
            saved.add(firstUnpinned, s);
        }
        // the oldest unpinned go first; pinned ones are never removed
        for (int i = saved.size() - 1; i >= 0 && saved.size() > GuiHelpers.s().maxSaved.get(); i--)
            if (!saved.get(i).pinned) saved.remove(i);
        selected = name;
        LOG.info("Crafting Helper: saved \"{}\" ({})", name, auto ? "auto" : "button");
        save();
        return true;
    }

    // ---- storage

    private void load() {
        if (loaded) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        loaded = true;
        try {
            if (!Files.exists(FILE)) return;
            CompoundTag root = NbtIo.read(FILE);
            if (root == null) return;
            var ops = mc.level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
            ListTag list = root.getListOrEmpty("recipes");
            for (int i = 0; i < list.size(); i++) {
                CompoundTag t = list.getCompoundOrEmpty(i);
                ItemStack out = ItemStack.OPTIONAL_CODEC.parse(ops, t.get("output")).result().orElse(ItemStack.EMPTY);
                ItemStack[] grid = new ItemStack[9];
                for (int j = 0; j < 9; j++) {
                    var tag = t.get("s" + j);
                    grid[j] = tag == null ? ItemStack.EMPTY : ItemStack.OPTIONAL_CODEC.parse(ops, tag).result().orElse(ItemStack.EMPTY);
                }
                String name = t.getStringOr("name", "");
                if (!name.isEmpty() && !out.isEmpty()) saved.add(new Saved(name, out, grid, t.getBooleanOr("pinned", false)));
            }
            sortPinned();
            panelDx = root.getIntOr("panelDx", UNSET);
            panelDy = root.getIntOr("panelDy", UNSET);
            btnDx = root.getIntOr("btnDx", UNSET);
            btnDy = root.getIntOr("btnDy", UNSET);
        } catch (Exception e) {
            LOG.warn("Crafting Helper: couldn't read {}: {}", FILE, e.toString());
        }
    }

    private void save() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        var ops = mc.level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        ListTag list = new ListTag();
        for (Saved s : saved) {
            CompoundTag t = new CompoundTag();
            t.putString("name", s.name);
            if (s.pinned) t.putBoolean("pinned", true);
            ItemStack.OPTIONAL_CODEC.encodeStart(ops, s.output).result().ifPresent(x -> t.put("output", x));
            for (int j = 0; j < 9; j++) {
                if (s.grid[j].isEmpty()) continue;
                int jj = j;
                ItemStack.OPTIONAL_CODEC.encodeStart(ops, s.grid[j]).result().ifPresent(x -> t.put("s" + jj, x));
            }
            list.add(t);
        }
        CompoundTag root = new CompoundTag();
        root.put("recipes", list);
        if (panelDx != UNSET) { root.putInt("panelDx", panelDx); root.putInt("panelDy", panelDy); }
        if (btnDx != UNSET) { root.putInt("btnDx", btnDx); root.putInt("btnDy", btnDy); }
        try {
            Files.createDirectories(FILE.getParent());
            NbtIo.write(root, FILE);
        } catch (Exception e) {
            LOG.warn("Crafting Helper: couldn't save {}: {}", FILE, e.toString());
        }
    }

    // ---- widgets

    static String fit(Font font, String s, int w) {
        if (font.width(s) <= w) return s;
        while (s.length() > 1 && font.width(s + "…") > w) s = s.substring(0, s.length() - 1);
        return s + "…";
    }

    static void frame(GuiGraphicsExtractor g, int x, int y, int w, int h, int bg, int border) {
        g.fill(x, y, x + w, y + h, bg);
        g.outline(x, y, w, h, border);
    }

    /**
     * A widget that can be dragged with the right mouse button held (a right-click that doesn't move is a normal
     * right-click), and put back with the middle button. Positions are offsets from the menu's top-left corner.
     */
    abstract static class Draggable extends AbstractWidget {
        // MC 26.3 numbers mouse buttons the SDL way: left 1, middle 2, right 3 (not GLFW's 0 / 2 / 1).
        static final int LEFT = com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT;
        static final int MIDDLE = com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_MIDDLE;
        static final int RIGHT = com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT;

        /**
         * The widget being dragged right now. Moves and the release come from the screen's own mouseDragged /
         * mouseReleased (AbstractContainerScreenMixin, before the slot code that would swallow them) - never from
         * MouseHandler.isRightPressed(), which only updates while no screen is open and so is stale in menus.
         */
        private static Draggable active;

        protected final AbstractContainerScreen<?> scr;
        protected final int menuLeft, menuTop;
        private boolean moved;
        private double grabX, grabY;
        private int startX, startY;
        private MouseButtonEvent rightPress;

        Draggable(AbstractContainerScreen<?> scr, int menuLeft, int menuTop, int dx, int dy, int w, int h) {
            super(menuLeft + dx, menuTop + dy, w, h, Component.empty());
            this.scr = scr;
            this.menuLeft = menuLeft;
            this.menuTop = menuTop;
            clamp();
        }

        /** Saves the new offset from the menu. */
        protected abstract void moved(int dx, int dy);

        /** Back to the default spot; returns its offset. */
        protected abstract int[] reset();

        protected abstract void leftClick(MouseButtonEvent event);

        /** A right-click that didn't drag. */
        protected void rightClick(MouseButtonEvent event) {}

        protected abstract void draw(GuiGraphicsExtractor g, int mouseX, int mouseY, boolean dragging);

        protected void clamp() {
            setX(Math.max(0, Math.min(getX(), scr.width - getWidth())));
            setY(Math.max(0, Math.min(getY(), scr.height - Math.min(getHeight(), 40))));
        }

        private boolean draggingNow() {
            return active == this && moved;
        }

        @Override
        protected final void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
            colours();
            draw(g, mouseX, mouseY, draggingNow());
        }

        @Override
        protected boolean isValidClickButton(MouseButtonInfo info) {
            int b = info.button();
            return b == LEFT || b == MIDDLE || b == RIGHT;
        }

        @Override
        public void onClick(MouseButtonEvent event, boolean doubleClick) {
            int b = event.button();
            if (b == RIGHT) {
                active = this;
                moved = false;
                grabX = event.x();
                grabY = event.y();
                startX = getX();
                startY = getY();
                rightPress = event;
            } else if (b == MIDDLE) {
                int[] d = reset();
                setX(menuLeft + d[0]);
                setY(menuTop + d[1]);
                clamp();
            } else if (b == LEFT) {
                super.playDownSound(Minecraft.getInstance().getSoundManager());
                leftClick(event);
            }
        }

        /** AbstractWidget plays the click sound for every valid button; only left clicks should click. */
        @Override
        public void playDownSound(net.minecraft.client.sounds.SoundManager sounds) {}

        /** From AbstractContainerScreenMixin mouseDragged (HEAD). True = it was our drag (the menu doesn't see it). */
        public static boolean onMouseDragged(AbstractContainerScreen<?> screen, MouseButtonEvent event) {
            Draggable d = active;
            if (d == null || event.button() != RIGHT) return false;
            if (d.scr != screen) { active = null; return false; } // left over from another screen
            if (!d.moved && Math.abs(event.x() - d.grabX) + Math.abs(event.y() - d.grabY) > 3) d.moved = true;
            if (d.moved) {
                d.setX(d.startX + (int) Math.round(event.x() - d.grabX));
                d.setY(d.startY + (int) Math.round(event.y() - d.grabY));
                d.clamp();
            }
            return true;
        }

        /** From AbstractContainerScreenMixin mouseReleased (HEAD). True = it ended our drag. */
        public static boolean onMouseReleased(AbstractContainerScreen<?> screen, MouseButtonEvent event) {
            Draggable d = active;
            if (d == null || event.button() != RIGHT) return false;
            active = null;
            if (d.scr != screen) return false;
            if (d.moved) d.moved(d.getX() - d.menuLeft, d.getY() - d.menuTop);
            else if (d.rightPress != null) d.rightClick(d.rightPress);
            d.moved = false;
            d.rightPress = null;
            return true;
        }

        /** A menu opened (or re-initialised): no drag carries over. */
        static void reset(AbstractContainerScreen<?> screen) {
            if (active != null && active.scr != screen) active = null;
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput out) {}
    }

    /** A dark card button with an accent bar, a title and a small grey second line. */
    static final class FancyButton extends Draggable {
        private final Supplier<String> label, sub;
        private final Supplier<Integer> accent;
        private final Runnable action;
        private final java.util.function.BiConsumer<Integer, Integer> onMoved;
        private final Supplier<int[]> onReset;

        FancyButton(AbstractContainerScreen<?> scr, int left, int top, int dx, int dy, int w, int h, Supplier<String> label, Supplier<String> sub,
                    Supplier<Integer> accent, Runnable action, java.util.function.BiConsumer<Integer, Integer> onMoved, Supplier<int[]> onReset) {
            super(scr, left, top, dx, dy, w, h);
            this.label = label;
            this.sub = sub;
            this.accent = accent;
            this.action = action;
            this.onMoved = onMoved;
            this.onReset = onReset;
        }

        @Override protected void moved(int dx, int dy) { onMoved.accept(dx, dy); }
        @Override protected int[] reset() { return onReset.get(); }
        @Override protected void leftClick(MouseButtonEvent event) { action.run(); }

        @Override
        protected void draw(GuiGraphicsExtractor g, int mouseX, int mouseY, boolean drag) {
            Font font = Minecraft.getInstance().font;
            int x = getX(), y = getY(), w = getWidth(), h = getHeight(), a = accent.get();
            boolean hov = isHovered() || drag;
            g.fill(x + 2, y + 2, x + w + 2, y + h + 2, 0x60000000); // shadow
            frame(g, x, y, w, h, hov ? BG_HOVER_CARD : BG, hov ? a : BORDER);
            g.fill(x + 1, y + 1, x + 3, y + h - 1, a);
            String s = drag ? "drag • release to drop" : sub.get();
            g.text(font, fit(font, label.get(), w - 10), x + 7, y + 3, TEXT, true);
            g.pose().pushMatrix();
            g.pose().translate(x + 7, y + h - 9);
            g.pose().scale(0.75f, 0.75f);
            g.text(font, fit(font, s, (int) ((w - 10) / 0.75f)), 0, 0, DIM, false);
            g.pose().popMatrix();
        }
    }

    /** The Crafting Menu's recipe list + ingredients, one widget that hit-tests its own parts. */
    static final class RecipePanel extends Draggable {
        private static final int STAR_W = 14, CROSS_W = 14, SECTION_H = 11, SHOW_H = 12, HINT_H = 18, PREVIEW_H = 62, FILL_H = 14;
        private final SavedRecipes m;
        private final int menuWidth;
        /** On the Recipes book: picking a recipe previews its grid in the panel (there's no grid to fill). */
        private final boolean book;
        /** Last frame's clickable parts. kind: 0 row, 1 star, 2 cross, 3 hide, 4 scroll up, 5 scroll down, 6 fold ingredients,
         *  7 once toggle, 8 fill x1, 9 fill xN, 10 fill max, 11 clear grid, 12 stop filling. */
        private record Hit(int x1, int y1, int x2, int y2, int kind, Saved s) {}
        private final List<Hit> hits = new ArrayList<>();

        RecipePanel(SavedRecipes m, AbstractContainerScreen<?> scr, int left, int top, int menuWidth, boolean book) {
            super(scr, left, top, m.panelDx == UNSET ? defaultDx(left, menuWidth) : m.panelDx, m.panelDy == UNSET ? 0 : m.panelDy, PANEL_W, 40);
            this.m = m;
            this.menuWidth = menuWidth;
            this.book = book;
        }

        private static int defaultDx(int left, int menuWidth) {
            return left - PANEL_W - 6 >= 2 ? -PANEL_W - 6 : menuWidth + 6; // no room on the left: the right side
        }

        @Override
        protected void moved(int dx, int dy) {
            m.panelDx = dx;
            m.panelDy = dy;
            m.save();
        }

        @Override
        protected int[] reset() {
            m.panelDx = UNSET;
            m.panelDy = UNSET;
            m.save();
            return new int[]{defaultDx(menuLeft, menuWidth), 0};
        }

        private int maxRows() {
            int room = scr.height - getY() - HEADER_H - SHOW_H - HINT_H - 2 * SECTION_H - 12 - (showFill() ? FILL_H : 0);
            if (m.selectedRecipe() != null && GuiHelpers.s().showIngredients.get()) room -= 16 + (GuiHelpers.s().ingredientsOpen.get() ? 4 * ING_ROW : 0);
            if (book && m.selectedRecipe() != null) room -= PREVIEW_H;
            return Math.max(3, Math.min(GuiHelpers.s().panelRows.get(), room / ROW_H));
        }

        private boolean showFill() {
            return !book && GuiHelpers.s().fillButtons.get() && m.selectedRecipe() != null;
        }

        /** Small text cut with "…" so it stays within maxW screen pixels. */
        private static void small(GuiGraphicsExtractor g, Font font, String s, int x, int y, int color, int maxW) {
            small(g, font, fit(font, s, (int) (maxW / 0.75f)), x, y, color);
        }

        private static void small(GuiGraphicsExtractor g, Font font, String s, int x, int y, int color) {
            g.pose().pushMatrix();
            g.pose().translate(x, y);
            g.pose().scale(0.75f, 0.75f);
            g.text(font, s, 0, 0, color, false);
            g.pose().popMatrix();
        }

        private static boolean in(int mx, int my, int x1, int y1, int x2, int y2) {
            return mx >= x1 && mx < x2 && my >= y1 && my < y2;
        }

        @Override
        protected void draw(GuiGraphicsExtractor g, int mouseX, int mouseY, boolean drag) {
            Font font = Minecraft.getInstance().font;
            m.load();
            hits.clear();
            int x = getX(), y = getY(), w = getWidth();
            List<Saved> list = m.listed();
            Saved sel = m.selectedRecipe();
            if (sel != null && !list.contains(sel)) sel = null;
            boolean selLocked = sel != null && locked(sel);
            Map<String, Integer> have = m.have(scr);
            List<Need> needs = sel != null && GuiHelpers.s().showIngredients.get() ? ingredients(sel, have) : List.of();
            int max = maxRows();
            m.scroll = Math.max(0, Math.min(m.scroll, list.size() - max));
            int rows = Math.max(0, Math.min(max, list.size() - m.scroll));
            boolean overflow = list.size() > max;
            boolean anyFav = false, anyRest = false;
            for (int i = m.scroll; i < m.scroll + rows; i++) { if (list.get(i).pinned) anyFav = true; else anyRest = true; }
            boolean sections = anyFav; // only split when there are favourites

            boolean fillRow = showFill() && sel != null;
            int h = HEADER_H + SHOW_H + (fillRow ? FILL_H : 0);
            if (list.isEmpty()) h += 34;
            else h += 2 + rows * ROW_H + (sections ? (anyFav ? SECTION_H : 0) + (anyRest ? SECTION_H : 0) : 0) + (overflow ? FOOT_H : 0);
            int previewTop = y + h + 2;
            if (book && sel != null) h += PREVIEW_H;
            int ingTop = y + h + 2;
            boolean ingOpen = GuiHelpers.s().ingredientsOpen.get();
            if (!needs.isEmpty()) h += 2 + 16 + (ingOpen ? needs.size() * ING_ROW : 0);
            int hintTop = y + h + 2;
            h += HINT_H + 2;
            setHeight(h);

            g.fill(x + 2, y + 2, x + w + 2, y + h + 2, 0x60000000); // shadow
            frame(g, x, y, w, h, BG, drag ? ACCENT : BORDER);
            g.fillGradient(x + 1, y + 1, x + w - 1, y + HEADER_H, HEADER, HEADER_END);
            g.text(font, drag ? "✥ Moving…" : "⚒ Crafting Helper", x + 5, y + 4, TEXT, true);
            String n = BrainTier.tierLabel(BrainTier.playerTier()) + "  " + list.size();
            g.text(font, n, x + w - 5 - font.width(n), y + 4, DIM, false);

            // what the grid shows
            int sy = y + HEADER_H + 1;
            if (sel != null) {
                String hide = "✕ hide";
                int hx = x + w - 5 - (int) (font.width(hide) * 0.75f);
                boolean hovHide = !drag && in(mouseX, mouseY, hx - 3, sy, x + w, sy + SHOW_H);
                String lbl = selLocked ? "LOCKED: " : book ? "Preview: " : "In grid: ";
                small(g, font, lbl, x + 5, sy + 3, selLocked ? RED : DIM);
                int nx = x + 5 + (int) (font.width(lbl) * 0.75f);
                int nameEnd = book ? hx - 4 : hx - 12 - (int) (font.width("\u2714 once") * 0.75f);
                small(g, font, fit(font, sel.name, (int) ((nameEnd - nx) / 0.75f)), nx, sy + 3, selLocked ? RED : ACCENT);
                if (selLocked && in(mouseX, mouseY, x, sy, hx - 3, sy + SHOW_H))
                    g.setTooltipForNextFrame(Component.literal(lockText(tier(sel)) + " (you have: " + BrainTier.playerSource() + ")"), mouseX, mouseY);
                small(g, font, hide, hx, sy + 3, hovHide ? RED : DIM);
                hits.add(new Hit(hx - 3, sy, x + w, sy + SHOW_H, 3, null));
                if (hovHide) g.setTooltipForNextFrame(Component.literal(book ? "Close the preview" : "Stop showing it in the grid"), mouseX, mouseY);
                if (!book) {
                    boolean once = GuiHelpers.s().hideOnceCrafted.get();
                    String ot = once ? "\u2714 once" : "once";
                    int ow = (int) (font.width(ot) * 0.75f);
                    int ox = hx - 8 - ow;
                    boolean hovOnce = !drag && in(mouseX, mouseY, ox - 3, sy, hx - 3, sy + SHOW_H);
                    small(g, font, ot, ox, sy + 3, once ? GREEN : hovOnce ? TEXT : FAINT);
                    hits.add(new Hit(ox - 3, sy, hx - 3, sy + SHOW_H, 7, null));
                    if (hovOnce) g.setComponentTooltipForNextFrame(font, List.of(
                        Component.literal("Stop showing once crafted: " + (once ? "ON" : "OFF")).withColor(once ? GREEN : TEXT),
                        Component.literal("When on, the recipe leaves the grid after you take the result.").withColor(DIM),
                        Component.literal("Click to turn " + (once ? "off" : "on")).withColor(ACCENT)), mouseX, mouseY);
                }
            } else {
                small(g, font, list.isEmpty() ? "" : book ? "Click a recipe to preview it" : "Click a recipe to show it", x + 5, sy + 3, DIM, w - 10);
            }

            if (fillRow) {
                int fy = sy + SHOW_H;
                if (m.filling()) {
                    String t = m.fillCrafts == 0 ? "Clearing the grid…  ✕ stop" : "Filling ×" + m.fillCrafts + "…  ✕ stop";
                    boolean hov = !drag && in(mouseX, mouseY, x + 3, fy, x + w - 3, fy + FILL_H - 1);
                    g.fill(x + 3, fy, x + w - 3, fy + FILL_H - 1, alpha(GOLD, hov ? 0x50 : 0x30));
                    t = fit(font, t, (int) ((w - 10) / 0.75f));
                    small(g, font, t, x + (w - (int) (font.width(t) * 0.75f)) / 2, fy + 4, hov ? TEXT : GOLD);
                    hits.add(new Hit(x + 3, fy, x + w - 3, fy + FILL_H - 1, 12, null));
                } else {
                    int fmax = selLocked ? 0 : m.maxFill(scr, sel);
                    String[] labels = {"Fill ×1", "×" + GuiHelpers.s().fillAmount.get(), "Max ×" + fmax, "Clear"};
                    String[] tips = {
                        "Put one craft's worth of " + sel.name + " into the grid",
                        "Put " + GuiHelpers.s().fillAmount.get() + " crafts' worth into the grid (scroll to change)",
                        fmax > 0 ? "Put as much as you have into the grid: " + fmax + " craft" + (fmax == 1 ? "" : "s") : "Not enough items in your inventory",
                        "Move everything in the grid back to your inventory"};
                    int bx = x + 4, gap = 2, bw = (w - 8 - 3 * gap) / 4;
                    for (int b = 0; b < 4; b++) {
                        int x1 = bx + b * (bw + gap), x2 = x1 + bw;
                        boolean ok = b == 3 || (!selLocked && fmax > 0);
                        boolean hov = !drag && in(mouseX, mouseY, x1, fy, x2, fy + FILL_H - 1);
                        g.fill(x1, fy, x2, fy + FILL_H - 1, alpha(b == 3 ? RED : ACCENT, !ok ? 0x14 : hov ? 0x60 : 0x30));
                        String lb = fit(font, labels[b], (int) ((bw - 2) / 0.75f));
                        int tw = (int) (font.width(lb) * 0.75f);
                        small(g, font, lb, x1 + (bw - tw) / 2, fy + 4, !ok ? FAINT : hov ? TEXT : alpha(TEXT, 0xD0));
                        hits.add(new Hit(x1, fy, x2, fy + FILL_H - 1, 8 + b, null));
                        if (hov) g.setTooltipForNextFrame(Component.literal(selLocked && b < 3 ? lockText(tier(sel)) : tips[b]), mouseX, mouseY);
                    }
                }
            }

            int cy = y + HEADER_H + SHOW_H + (fillRow ? FILL_H : 0) + 2;
            if (list.isEmpty()) {
                g.text(font, m.saved.stream().noneMatch(sv -> atStation(sv.name)) ? "No saved recipes here." : "All saved recipes locked.", x + 6, cy + 2, DIM, false);
                small(g, font, "Open a recipe (Viewing … Recipe)", x + 6, cy + 14, DIM, w - 12);
                small(g, font, "and press ★ Save recipe.", x + 6, cy + 22, DIM, w - 12);
            }
            Boolean lastFav = null;
            for (int r = 0; r < rows; r++) {
                Saved s = list.get(m.scroll + r);
                boolean lockedRow = locked(s);
                if (sections && (lastFav == null || lastFav != s.pinned)) {
                    small(g, font, s.pinned ? "★ FAVOURITES" : "RECENT", x + 6, cy + 3, s.pinned ? GOLD : DIM);
                    g.fill(x + 6 + (int) (font.width(s.pinned ? "★ FAVOURITES" : "RECENT") * 0.75f) + 4, cy + 6, x + w - 6, cy + 7, alpha(TEXT, 0x40));
                    cy += SECTION_H;
                }
                lastFav = s.pinned;
                int ry = cy;
                cy += ROW_H;
                boolean isSel = s == sel;
                boolean onStar = !drag && in(mouseX, mouseY, x + 2, ry, x + 2 + STAR_W, ry + ROW_H);
                boolean onCross = !drag && in(mouseX, mouseY, x + w - 2 - CROSS_W, ry, x + w - 2, ry + ROW_H);
                boolean onRow = !drag && !onStar && !onCross && in(mouseX, mouseY, x + 2 + STAR_W, ry, x + w - 2 - CROSS_W, ry + ROW_H);
                hits.add(new Hit(x + 2, ry, x + 2 + STAR_W, ry + ROW_H, 1, s));
                hits.add(new Hit(x + w - 2 - CROSS_W, ry, x + w - 2, ry + ROW_H, 2, s));
                hits.add(new Hit(x + 2 + STAR_W, ry, x + w - 2 - CROSS_W, ry + ROW_H, 0, s));

                if (isSel) g.fill(x + 2, ry, x + w - 2, ry + ROW_H - 1, BG_SEL);
                else if (onRow) g.fill(x + 2 + STAR_W, ry, x + w - 2 - CROSS_W, ry + ROW_H - 1, BG_HOVER);
                else if (r % 2 == 0) g.fill(x + 2, ry, x + w - 2, ry + ROW_H - 1, alpha(TEXT, 0x10));
                if (isSel) g.fill(x + 2, ry, x + 4, ry + ROW_H - 1, ACCENT);
                // star: its own little button
                if (onStar) g.fill(x + 3, ry + 3, x + 1 + STAR_W, ry + ROW_H - 4, alpha(GOLD, 0x40));
                g.text(font, "★", x + 5, ry + 6, s.pinned ? GOLD : onStar ? lighter(GOLD, 0.5) : FAINT, false);
                g.item(s.output, x + 2 + STAR_W + 1, ry + 2);
                int tx = x + 2 + STAR_W + 20, tw = w - 2 - CROSS_W - (tx - x) - 2;
                int t = tier(s);
                String badge = t > 0 ? BrainTier.tierLabel(t) : "";
                int bw = badge.isEmpty() ? 0 : (int) (font.width(badge) * 0.75f) + 4;
                final int tierW = bw;
                // how many times you can craft it
                if (GuiHelpers.s().showCraftCount.get()) {
                    int c = crafts(ingredients(s, have));
                    String ct = countText(c);
                    int cw = font.width(ct);
                    int cx = x + w - 2 - CROSS_W - bw - (bw > 0 ? 3 : 1) - cw;
                    g.text(font, ct, cx, ry + 6, lockedRow ? alpha(RED, 0xA0) : c > 0 ? GREEN : FAINT, false);
                    if (!drag && in(mouseX, mouseY, cx - 1, ry, cx + cw + 1, ry + ROW_H))
                        g.setTooltipForNextFrame(Component.literal(lockedRow ? "You could craft it " + c + " times, but " + lockText(t).toLowerCase(Locale.ROOT)
                            : c > 0 ? "You can craft it " + c + " time" + (c == 1 ? "" : "s") + " with what you have" + backpackNote() : "You're missing items for it" + backpackNote()), mouseX, mouseY);
                    bw += cw + 3;
                }
                if (lockedRow) {
                    // can be looked at, not crafted: dimmed, red tier badge and a CAN'T CRAFT tag
                    g.text(font, fit(font, s.name, tw - bw), tx, ry + 3, alpha(TEXT, 0x90), false);
                    small(g, font, isSel ? "\u2716 CAN'T CRAFT \u2022 " + (book ? "PREVIEW" : "SHOWING") : "\u2716 CAN'T CRAFT", tx, ry + 12, RED, tw);
                } else if (isSel) {
                    g.text(font, fit(font, s.name, tw - bw), tx, ry + 3, TEXT, false);
                    small(g, font, book ? "PREVIEW" : "SHOWING", tx, ry + 12, ACCENT);
                } else {
                    g.text(font, fit(font, s.name, tw - bw), tx, ry + 6, onRow ? TEXT : alpha(TEXT, 0xD8), false);
                }
                if (!badge.isEmpty()) {
                    int bx = x + w - 2 - CROSS_W - tierW - 1;
                    g.fill(bx, ry + 5, bx + tierW, ry + 13, alpha(lockedRow ? RED : GOLD, 0x50));
                    small(g, font, badge, bx + 2, ry + 7, lockedRow ? RED : GOLD);
                }
                // cross: its own little button
                if (onCross) g.fill(x + w - 1 - CROSS_W, ry + 3, x + w - 3, ry + ROW_H - 4, alpha(RED, 0x40));
                g.text(font, "✕", x + w - CROSS_W + 1, ry + 6, onCross ? RED : FAINT, false);

                if (onStar) g.setTooltipForNextFrame(Component.literal(s.pinned ? "Unfavourite" : "Favourite (kept at the top, never auto-removed)"), mouseX, mouseY);
                else if (onCross) g.setTooltipForNextFrame(Component.literal("Remove " + s.name), mouseX, mouseY);
                else if (onRow && mouseX < tx - 2) g.setTooltipForNextFrame(font, s.output, mouseX, mouseY);
                else if (onRow && lockedRow) g.setTooltipForNextFrame(Component.literal(lockText(t) + " (you have: " + BrainTier.playerSource() + "). " + (isSel ? "Click to stop showing it" : "Click to look at it anyway")), mouseX, mouseY);
                else if (onRow) g.setTooltipForNextFrame(Component.literal(isSel ? "Click to stop showing it" : book ? "Click to preview it" : "Click to show it in the grid"), mouseX, mouseY);
            }
            if (overflow && !list.isEmpty()) {
                int fy = cy;
                String mid = (m.scroll + 1) + "-" + (m.scroll + rows) + " of " + list.size();
                g.text(font, mid, x + (w - font.width(mid)) / 2, fy + 2, DIM, false);
                boolean up = m.scroll > 0, down = m.scroll + rows < list.size();
                g.text(font, "▲", x + 6, fy + 2, up ? TEXT : FAINT, false);
                g.text(font, "▼", x + w - 12, fy + 2, down ? TEXT : FAINT, false);
                hits.add(new Hit(x, fy, x + w / 2, fy + FOOT_H, 4, null));
                hits.add(new Hit(x + w / 2, fy, x + w, fy + FOOT_H, 5, null));
            }

            if (book && sel != null) {
                // the recipe's grid and output, drawn here since the book has no grid
                int gx = x + 10, gy = previewTop + 4;
                for (int i = 0; i < 9; i++) {
                    int cx = gx + (i % 3) * 18, cyy = gy + (i / 3) * 18;
                    g.fill(cx, cyy, cx + 17, cyy + 17, alpha(TEXT, 0x14));
                    g.outline(cx, cyy, 17, 17, BORDER);
                    ItemStack st = sel.grid[i];
                    if (st.isEmpty()) continue;
                    g.item(st, cx, cyy);
                    if (st.getCount() > 1) g.itemDecorations(font, st, cx, cyy);
                    if (!drag && in(mouseX, mouseY, cx, cyy, cx + 17, cyy + 17)) g.setTooltipForNextFrame(font, st, mouseX, mouseY);
                }
                g.text(font, "\u2192", gx + 60, gy + 22, selLocked ? RED : DIM, false);
                int ox = gx + 78, oy = gy + 16;
                g.fill(ox - 3, oy - 3, ox + 20, oy + 20, alpha(selLocked ? RED : ACCENT, 0x30));
                g.outline(ox - 3, oy - 3, 23, 23, selLocked ? RED : ACCENT);
                g.item(sel.output, ox + 1, oy + 1);
                if (sel.output.getCount() > 1) g.itemDecorations(font, sel.output, ox + 1, oy + 1);
                if (!drag && in(mouseX, mouseY, ox - 3, oy - 3, ox + 20, oy + 20)) g.setTooltipForNextFrame(font, sel.output, mouseX, mouseY);
                if (selLocked) small(g, font, "\u2716 can't craft", ox - 6, gy + 44, RED);
                else if (GuiHelpers.s().showCraftCount.get()) {
                    int c = crafts(ingredients(sel, have));
                    small(g, font, c > 0 ? countText(c) + " craftable" : "missing items", ox - 6, gy + 44, c > 0 ? GREEN : RED);
                }
            }

            if (!needs.isEmpty()) {
                g.fill(x + 4, ingTop - 1, x + w - 4, ingTop, BORDER);
                int crafts = crafts(needs);
                // the header folds / unfolds the list
                String head = (ingOpen ? "\u25BE " : "\u25B8 ") + "Ingredients";
                int headW = font.width(head) + 4;
                boolean onFold = !drag && in(mouseX, mouseY, x + 3, ingTop + 1, x + 6 + headW, ingTop + 15);
                if (onFold) g.fill(x + 3, ingTop + 2, x + 6 + headW, ingTop + 14, BG_HOVER);
                g.text(font, head, x + 6, ingTop + 4, onFold ? TEXT : DIM, false);
                hits.add(new Hit(x + 3, ingTop + 1, x + 6 + headW, ingTop + 15, 6, null));
                if (onFold) g.setTooltipForNextFrame(Component.literal(ingOpen ? "Hide the ingredient list" : "Show the ingredient list"), mouseX, mouseY);
                String c = selLocked ? "can't craft" : crafts > 0 ? "\u00D7" + crafts + " craftable" : "missing items";
                g.text(font, c, x + w - 6 - font.width(c), ingTop + 4, !selLocked && crafts > 0 ? GREEN : RED, false);
                if (selLocked && in(mouseX, mouseY, x, ingTop, x + w, ingTop + 14))
                    g.setTooltipForNextFrame(Component.literal(lockText(tier(sel)) + " (you have: " + BrainTier.playerSource() + ")"), mouseX, mouseY);
                for (int i = 0; ingOpen && i < needs.size(); i++) {
                    Need nd = needs.get(i);
                    int iy = ingTop + 16 + i * ING_ROW;
                    g.item(nd.icon(), x + 6, iy);
                    String cnt = Math.min(nd.have(), 9999) + "/" + nd.need();
                    int col = nd.have() >= nd.need() ? GREEN : nd.have() > 0 ? GOLD : RED;
                    g.text(font, cnt, x + 25, iy + 4, col, false);
                    int nx = x + 25 + font.width(cnt) + 5;
                    g.text(font, fit(font, nd.name(), x + w - 6 - nx), nx, iy + 4, alpha(TEXT, 0xD0), false);
                    if (!drag && in(mouseX, mouseY, x + 4, iy, x + w - 4, iy + 16)) g.setTooltipForNextFrame(font, nd.icon(), mouseX, mouseY);
                }
            }

            g.fill(x + 4, hintTop - 1, x + w - 4, hintTop, BORDER);
            small(g, font, (book ? "click: preview" : "click: show") + "  \u2605 fav  \u2715 remove", x + 5, hintTop + 2, HINT, w - 10);
            small(g, font, "hold right-click: move  middle: reset", x + 5, hintTop + 10, HINT, w - 10);
        }

        private Hit hitAt(double mx, double my) {
            for (Hit h : hits) if (mx >= h.x1() && mx < h.x2() && my >= h.y1() && my < h.y2()) return h;
            return null;
        }

        @Override
        protected void leftClick(MouseButtonEvent event) {
            Hit h = hitAt(event.x(), event.y());
            String what = h == null ? "nothing" : switch (h.kind()) {
                case 0 -> "show " + h.s().name;
                case 1 -> "favourite " + h.s().name;
                case 2 -> "remove " + h.s().name;
                case 3 -> "hide";
                case 4 -> "scroll up";
                case 6 -> "fold ingredients";
                case 7 -> "once-crafted toggle";
                case 8, 9, 10, 11, 12 -> "fill button " + h.kind();
                default -> "scroll down";
            };
            LOG.info("Crafting Helper: click {} at {},{} (panel x {}..{}) -> {}", event.button(), (int) event.x(), (int) event.y(), getX(), getX() + getWidth(), what);
            if (h == null) return;
            switch (h.kind()) {
                case 0 -> m.selected = h.s() == m.selectedRecipe() ? null : h.s().name;
                case 1 -> m.togglePin(h.s());
                case 2 -> m.remove(h.s());
                case 3 -> m.selected = null;
                case 4 -> m.scroll = Math.max(0, m.scroll - 1);
                case 6 -> GuiHelpers.s().ingredientsOpen.set(!GuiHelpers.s().ingredientsOpen.get());
                case 7 -> GuiHelpers.s().hideOnceCrafted.set(!GuiHelpers.s().hideOnceCrafted.get());
                case 8 -> m.startFill(scr, 1);
                case 9 -> m.startFill(scr, GuiHelpers.s().fillAmount.get());
                case 10 -> m.startFill(scr, Integer.MAX_VALUE);
                case 11 -> m.startFill(scr, 0);
                case 12 -> m.stopFill("stopped by click");
                default -> m.scroll++;
            }
        }

        @Override
        public boolean mouseScrolled(double mx, double my, double h, double v) {
            if (!isMouseOver(mx, my) || v == 0) return false;
            Hit hh = hitAt(mx, my);
            if (hh != null && hh.kind() == 9) {
                var fa = GuiHelpers.s().fillAmount;
                fa.set(Math.max(1, Math.min(64, fa.get() + (v > 0 ? 1 : -1))));
                return true;
            }
            m.scroll = Math.max(0, m.scroll + (v > 0 ? -1 : 1));
            return true;
        }
    }
}
