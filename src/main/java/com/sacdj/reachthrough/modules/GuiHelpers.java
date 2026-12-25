package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.Notices;
import com.sacdj.reachthrough.ReachThroughAddon;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.ColorSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.KeybindSetting;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.StringSetting;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * GUI Helpers: menu add-ons that aren't item info. The Menu Total group (sell value, purse, purse in shops; moved here
 * from Item Info, same setting names) and the Crafting Helper (what used to be the Saved Recipes module).
 */
@Works(Works.Where.MiningMasters)
public class GuiHelpers extends Module {
    private final SettingGroup sgMenuTotal = settings.createGroup("Menu Total");

    public enum TotalPos { Above, Below, TitleRow }

    public final Setting<Boolean> menuTotal = sgMenuTotal.add(new BoolSetting.Builder()
        .name("menu-total")
        .description("In menus whose title matches menu-total-regex (the Sell Items menu), show what everything you've put in is worth.")
        .defaultValue(true)
        .build()
    );

    public final Setting<String> menuTotalRegex = sgMenuTotal.add(new StringSetting.Builder()
        .name("menu-total-regex")
        .description("Menu titles that get the total (regex).")
        .defaultValue("(?i)sell items")
        .visible(menuTotal::get)
        .build()
    );

    public final Setting<String> menuTotalFormat = sgMenuTotal.add(new StringSetting.Builder()
        .name("menu-total-format")
        .description("{total} = full amount, {short} = 15.2k style, {items} = item count, {stacks} = filled slots.")
        .defaultValue("Sell value: {total}  ({items} items)")
        .visible(menuTotal::get)
        .build()
    );

    public final Setting<TotalPos> menuTotalPos = sgMenuTotal.add(new EnumSetting.Builder<TotalPos>()
        .name("menu-total-position")
        .description("Above or below the menu, or on the title row (right side).")
        .defaultValue(TotalPos.Above)
        .visible(menuTotal::get)
        .build()
    );

    public final Setting<SettingColor> menuTotalColor = sgMenuTotal.add(new ColorSetting.Builder()
        .name("menu-total-color")
        .defaultValue(new SettingColor(255, 230, 90, 255))
        .visible(menuTotal::get)
        .build()
    );

    public final Setting<Boolean> menuTotalHideEmpty = sgMenuTotal.add(new BoolSetting.Builder()
        .name("hide-when-empty")
        .description("Don't show the total while nothing worth money is in the menu.")
        .defaultValue(false)
        .visible(menuTotal::get)
        .build()
    );

    public final Setting<Boolean> menuPurse = sgMenuTotal.add(new BoolSetting.Builder()
        .name("menu-purse")
        .description("In the same menus, also show the money in your purse (read from the sidebar / tab list).")
        .defaultValue(true)
        .build()
    );

    public final Setting<String> menuPurseFormat = sgMenuTotal.add(new StringSetting.Builder()
        .name("menu-purse-format")
        .description("{purse} = your purse, {short} = 15.2k style, {after} = purse + the menu's sell value, {aftershort} = that in 15.2k style.")
        .defaultValue("Purse: {purse}  \u2192  {after} after selling")
        .visible(menuPurse::get)
        .build()
    );

    public final Setting<String> menuPurseLabel = sgMenuTotal.add(new StringSetting.Builder()
        .name("menu-purse-label")
        .description("Text in front of your money on the sidebar / tab list line, e.g. \"Purse\". Empty = the first \u00A2 amount.")
        .defaultValue("")
        .visible(menuPurse::get)
        .build()
    );

    public final Setting<SettingColor> menuPurseColor = sgMenuTotal.add(new ColorSetting.Builder()
        .name("menu-purse-color")
        .defaultValue(new SettingColor(120, 230, 120, 255))
        .visible(menuPurse::get)
        .build()
    );

    public final Setting<Boolean> shopPurse = sgMenuTotal.add(new BoolSetting.Builder()
        .name("purse-in-shops")
        .description("Show your purse in any menu where you can buy something: its title matches shop-title-regex, or an item in it has a price (price-lore-regex). Hovering a priced item shows what you'd have left, in red if you can't afford it.")
        .defaultValue(true)
        .build()
    );

    public final Setting<String> shopTitleRegex = sgMenuTotal.add(new StringSetting.Builder()
        .name("shop-title-regex")
        .defaultValue("(?i)shop|store|buy|merchant|trader|market|purchase|vendor")
        .visible(shopPurse::get)
        .build()
    );

    public final Setting<String> priceLoreRegex = sgMenuTotal.add(new StringSetting.Builder()
        .name("price-lore-regex")
        .description("A lore line matching this is a price; the \u00A2 amount on it is what the item costs.")
        .defaultValue("(?i)(cost|price|buy|purchase|pay)\\b.*\u00A2")
        .visible(shopPurse::get)
        .build()
    );

    public final Setting<String> shopPurseFormat = sgMenuTotal.add(new StringSetting.Builder()
        .name("shop-purse-format")
        .description("{purse} = your purse, {short} = 15.2k style.")
        .defaultValue("Purse: {purse}")
        .visible(shopPurse::get)
        .build()
    );

    public final Setting<String> shopAfterFormat = sgMenuTotal.add(new StringSetting.Builder()
        .name("shop-after-format")
        .description("Added while you hover something with a price. {price}, {after} = purse - price, {aftershort}.")
        .defaultValue("  \u2192  {after} after buying")
        .visible(shopPurse::get)
        .build()
    );


    private final SettingGroup sgCraft = settings.createGroup("Crafting Helper");

    public final Setting<Boolean> craftingHelper = sgCraft.add(new BoolSetting.Builder()
        .name("crafting-helper")
        .description("Saved Recipes: recipes from Viewing Recipe menus are saved, and the one you pick shows in the Crafting Menu's grid.")
        .defaultValue(true)
        .build());

    public final Setting<Boolean> autoSave = sgCraft.add(new BoolSetting.Builder()
        .name("auto-save-viewed")
        .description("Save a recipe as soon as you open its Viewing Recipe menu (newest first), so you don't have to press Save.")
        .defaultValue(false)
        .visible(craftingHelper::get)
        .build());

    public final Setting<Integer> maxSaved = sgCraft.add(new IntSetting.Builder()
        .name("max-saved")
        .description("Most recipes kept; the oldest go first.")
        .defaultValue(20)
        .range(1, 100)
        .sliderRange(1, 50)
        .visible(craftingHelper::get)
        .build());

    public final Setting<Boolean> autoShow = sgCraft.add(new BoolSetting.Builder()
        .name("show-last-viewed")
        .description("When the Crafting Menu opens, show the recipe you viewed or saved last.")
        .defaultValue(true)
        .visible(craftingHelper::get)
        .build());

    public final Setting<Boolean> ghosts = sgCraft.add(new BoolSetting.Builder()
        .name("ghost-items")
        .description("Show the selected recipe's items see-through in the empty crafting grid slots.")
        .defaultValue(true)
        .visible(craftingHelper::get)
        .build());

    public final Setting<Integer> ghostOpacity = sgCraft.add(new IntSetting.Builder()
        .name("ghost-opacity")
        .description("How visible the ghost items are, in percent (lower = more see-through).")
        .defaultValue(45)
        .range(10, 100)
        .sliderRange(10, 100)
        .visible(() -> craftingHelper.get() && ghosts.get())
        .build());

    public final Setting<Boolean> ghostTooltips = sgCraft.add(new BoolSetting.Builder()
        .name("ghost-tooltips")
        .description("Hovering an empty grid slot shows the ghost item's tooltip (name and lore).")
        .defaultValue(true)
        .visible(() -> craftingHelper.get() && ghosts.get())
        .build());

    public final Setting<Boolean> hideOnceCrafted = sgCraft.add(new BoolSetting.Builder()
        .name("hide-once-crafted")
        .description("Stop showing a recipe in the grid once you've crafted it (taken the result out). Also the \"once\" button on the panel.")
        .defaultValue(false)
        .visible(craftingHelper::get)
        .build());

    public final Setting<Boolean> fillButtons = sgCraft.add(new BoolSetting.Builder()
        .name("fill-buttons")
        .description("Fill buttons on the panel in the Crafting Menu: put the picked recipe's items into the grid from your inventory. x1 = one craft, xN = fill-amount crafts (scroll on it to change), Max = as many as you have, Clear = grid back to your inventory. Wrong items in the grid are moved out first.")
        .defaultValue(true)
        .visible(craftingHelper::get)
        .build());

    public final Setting<Integer> fillAmount = sgCraft.add(new IntSetting.Builder()
        .name("fill-amount")
        .description("Crafts the xN fill button puts in. Scroll on the button to change it.")
        .defaultValue(4)
        .range(1, 64)
        .sliderRange(1, 64)
        .visible(() -> craftingHelper.get() && fillButtons.get())
        .build());

    public final Setting<Boolean> fillPartial = sgCraft.add(new BoolSetting.Builder()
        .name("fill-partial")
        .description("When you don't have enough for even one craft, a fill button still puts in what you have, and tells you what's missing (and how much of it is in your backpacks). Off = it puts nothing in.")
        .defaultValue(true)
        .visible(() -> craftingHelper.get() && fillButtons.get())
        .build());

    public final Setting<Integer> fillSpeed = sgCraft.add(new IntSetting.Builder()
        .name("fill-clicks-per-tick")
        .description("How many menu clicks filling sends each tick. Lower it if the server drops items back.")
        .defaultValue(3)
        .range(1, 20)
        .sliderRange(1, 10)
        .visible(() -> craftingHelper.get() && fillButtons.get())
        .build());

    public final Setting<Boolean> ghostClickRecipe = sgCraft.add(new BoolSetting.Builder()
        .name("ghost-click-recipe")
        .description("Click a ghost item in the crafting grid: opens the Recipes menu (its Recipes button) and searches for that item.")
        .defaultValue(true)
        .visible(() -> craftingHelper.get() && ghosts.get())
        .build());

    public final Setting<Boolean> ghostClickHintAlways = sgCraft.add(new BoolSetting.Builder()
        .name("ghost-click-hint-always")
        .description("Show the \"Click: find its recipe\" hint when hovering a ghost even while ghost-tooltips is off (just the hint then).")
        .defaultValue(true)
        .visible(() -> craftingHelper.get() && ghosts.get() && ghostClickRecipe.get())
        .build());

    public final Setting<Boolean> wrongRed = sgCraft.add(new BoolSetting.Builder()
        .name("mark-wrong-items")
        .description("Tint a grid slot red when it holds something other than the selected recipe's item.")
        .defaultValue(true)
        .visible(craftingHelper::get)
        .build());


    public final Setting<Boolean> showIngredients = sgCraft.add(new BoolSetting.Builder()
        .name("show-ingredients")
        .description("Under the recipe list: the picked recipe's ingredients as have / need, and how many times you can craft it.")
        .defaultValue(true)
        .visible(craftingHelper::get)
        .build());

    public final Setting<Boolean> perStation = sgCraft.add(new BoolSetting.Builder()
        .name("per-station")
        .description("Each crafting station (crafting table, Smoothie Maker...) lists only its own saved recipes, learned from the recipes its Recipes book shows (every page of a book is the same station). Off: every saved recipe shows at every station.")
        .defaultValue(true)
        .visible(craftingHelper::get)
        .build());

    public final Setting<Boolean> showLocked = sgCraft.add(new BoolSetting.Builder()
        .name("show-locked")
        .description("List saved recipes your gear doesn't unlock (needs a Big Brain / Crystallized Brain worn, or the Neural Chip in your accessory bag). They're marked CAN'T CRAFT everywhere they show.")
        .defaultValue(true)
        .visible(craftingHelper::get)
        .build());

    public final Setting<Boolean> ingredientsOpen = sgCraft.add(new BoolSetting.Builder()
        .name("ingredients-open")
        .description("The ingredient list is unfolded (click its header in the panel to fold / unfold it).")
        .defaultValue(true)
        .visible(() -> craftingHelper.get() && showIngredients.get())
        .build());

    public final Setting<Boolean> showCraftCount = sgCraft.add(new BoolSetting.Builder()
        .name("craft-count")
        .description("Show how many times you can craft each recipe (on its row, under the Crafting Menu's output slot, and in the book preview).")
        .defaultValue(true)
        .visible(craftingHelper::get)
        .build());

    public final Setting<Boolean> craftFromBackpacks = sgCraft.add(new BoolSetting.Builder()
        .name("count-backpacks")
        .description("Count what's in your backpacks too (Backpacks group).")
        .defaultValue(true)
        .visible(craftingHelper::get)
        .build());

    public final Setting<Integer> panelRows = sgCraft.add(new IntSetting.Builder()
        .name("panel-rows")
        .description("Most recipes listed at once in the Crafting Menu panel (scroll for the rest).")
        .defaultValue(8)
        .range(3, 20)
        .sliderRange(3, 15)
        .visible(craftingHelper::get)
        .build());

    // ---- colours of the Crafting Helper panel, Save card and search bar (right under the Crafting Helper group)

    private final SettingGroup sgColours = settings.createGroup("Crafting Helper Colours");

    public enum Theme { Custom, Blue, Purple, Green, Red, Gold, Dark, Vanilla }

    public final Setting<Theme> theme = sgColours.add(new EnumSetting.Builder<Theme>()
        .name("theme")
        .description("Pick a ready-made colour set for the Crafting Helper panel, Save card and search bar (sets the colours below; change any of them after to fine-tune).")
        .defaultValue(Theme.Custom)
        .onChanged(this::applyTheme)
        .build());

    @SuppressWarnings("unused")
    private final Setting<Boolean> resetColours = sgColours.add(new com.sacdj.reachthrough.alerts.ActionSetting(
        "reset-colors", "Back to the default (blue) colours.", "Reset colours", () -> applyTheme(Theme.Blue), null));

    public final Setting<SettingColor> colBackground = sgColours.add(new ColorSetting.Builder()
        .name("background-color")
        .description("Panel / card background.")
        .defaultValue(new SettingColor(20, 24, 33, 224))
        .build());

    public final Setting<SettingColor> colBorder = sgColours.add(new ColorSetting.Builder()
        .name("border-color")
        .description("Panel outline.")
        .defaultValue(new SettingColor(43, 51, 69, 255))
        .build());

    public final Setting<SettingColor> colAccent = sgColours.add(new ColorSetting.Builder()
        .name("accent-color")
        .description("The picked recipe, Save card, search bar focus, matches.")
        .defaultValue(new SettingColor(90, 169, 255, 255))
        .build());

    public final Setting<SettingColor> colHeader = sgColours.add(new ColorSetting.Builder()
        .name("header-color")
        .description("The panel's title bar (fades to a darker shade).")
        .defaultValue(new SettingColor(44, 92, 158, 255))
        .build());

    public final Setting<SettingColor> colText = sgColours.add(new ColorSetting.Builder()
        .name("text-color")
        .description("Main text.")
        .defaultValue(new SettingColor(240, 243, 250, 255))
        .build());

    public final Setting<SettingColor> colDimText = sgColours.add(new ColorSetting.Builder()
        .name("dim-text-color")
        .description("Grey text: hints, counts, faded icons.")
        .defaultValue(new SettingColor(154, 163, 181, 255))
        .build());

    public final Setting<SettingColor> colFavourite = sgColours.add(new ColorSetting.Builder()
        .name("favourite-color")
        .description("Favourite stars, not-enough bars, menu buttons in search.")
        .defaultValue(new SettingColor(255, 200, 87, 255))
        .build());

    public final Setting<SettingColor> colRemove = sgColours.add(new ColorSetting.Builder()
        .name("remove-color")
        .description("Remove crosses, missing items, none found.")
        .defaultValue(new SettingColor(255, 90, 90, 255))
        .build());

    public final Setting<SettingColor> colGood = sgColours.add(new ColorSetting.Builder()
        .name("good-color")
        .description("Saved, have-enough counts, craftable, found.")
        .defaultValue(new SettingColor(107, 230, 117, 255))
        .build());

    public final Setting<SettingColor> colWrongItem = sgColours.add(new ColorSetting.Builder()
        .name("wrong-item-color")
        .description("Tint over a grid slot holding the wrong item.")
        .defaultValue(new SettingColor(255, 48, 48, 128))
        .build());

    public final Setting<SettingColor> colSearchDim = sgColours.add(new ColorSetting.Builder()
        .name("search-dim-color")
        .description("Laid over items that don't match the search.")
        .defaultValue(new SettingColor(16, 18, 24, 208))
        .build());

    private static void put(Setting<SettingColor> s, int r, int g, int b, int a) {
        s.set(new SettingColor(r, g, b, a));
    }

    /** Sets the colours to a ready-made set (Custom leaves them alone). */
    private void applyTheme(Theme t) {
        int[][] p = switch (t) {
            // background, border, accent, header, text, dim text, favourite, remove, good
            case Blue -> new int[][]{{20, 24, 33, 224}, {43, 51, 69}, {90, 169, 255}, {44, 92, 158}, {240, 243, 250}, {154, 163, 181}, {255, 200, 87}, {255, 90, 90}, {107, 230, 117}};
            case Purple -> new int[][]{{26, 20, 36, 224}, {58, 44, 78}, {180, 120, 255}, {100, 60, 160}, {240, 236, 250}, {170, 155, 190}, {255, 200, 87}, {255, 90, 110}, {120, 230, 150}};
            case Green -> new int[][]{{18, 28, 22, 224}, {40, 64, 48}, {100, 220, 140}, {40, 120, 70}, {236, 248, 240}, {150, 180, 160}, {255, 210, 90}, {255, 95, 95}, {160, 240, 120}};
            case Red -> new int[][]{{32, 18, 20, 224}, {70, 40, 44}, {255, 110, 110}, {150, 45, 50}, {250, 238, 238}, {190, 150, 155}, {255, 200, 87}, {255, 150, 60}, {120, 230, 130}};
            case Gold -> new int[][]{{30, 26, 16, 224}, {70, 60, 35}, {255, 200, 80}, {150, 110, 30}, {250, 245, 230}, {190, 175, 140}, {255, 235, 130}, {255, 95, 80}, {150, 230, 110}};
            case Dark -> new int[][]{{12, 12, 12, 235}, {50, 50, 50}, {200, 200, 200}, {60, 60, 60}, {235, 235, 235}, {140, 140, 140}, {255, 200, 87}, {255, 90, 90}, {120, 220, 120}};
            case Vanilla -> new int[][]{{198, 198, 198, 240}, {85, 85, 85}, {60, 90, 200}, {139, 139, 139}, {40, 40, 40}, {85, 85, 85}, {200, 140, 0}, {190, 30, 30}, {30, 140, 40}};
            case Custom -> null;
        };
        if (p == null) return;
        put(colBackground, p[0][0], p[0][1], p[0][2], p[0][3]);
        put(colBorder, p[1][0], p[1][1], p[1][2], 255);
        put(colAccent, p[2][0], p[2][1], p[2][2], 255);
        put(colHeader, p[3][0], p[3][1], p[3][2], 255);
        put(colText, p[4][0], p[4][1], p[4][2], 255);
        put(colDimText, p[5][0], p[5][1], p[5][2], 255);
        put(colFavourite, p[6][0], p[6][1], p[6][2], 255);
        put(colRemove, p[7][0], p[7][1], p[7][2], 255);
        put(colGood, p[8][0], p[8][1], p[8][2], 255);
        if (t == Theme.Vanilla) put(colSearchDim, 60, 60, 60, 200);
        else put(colSearchDim, 16, 18, 24, 208);
    }

    // ---- backpacks: remembered when opened, counted by Crafting Helper, goals and the museum HUD

    private final SettingGroup sgProcessor = settings.createGroup("Processor Outputs");

    public final Setting<Boolean> processorOutputs = sgProcessor.add(new BoolSetting.Builder()
        .name("processor-outputs")
        .description("A panel beside the Processor menu: every item in it that can be processed and what it turns into (×count, chance odds; hover an output for its tooltip).")
        .defaultValue(true)
        .build());

    public final Setting<Boolean> processorOutputTotals = sgProcessor.add(new BoolSetting.Builder()
        .name("processor-output-totals")
        .description("The panel shows how much comes out of all of it (5 inputs = 1 roll: 65 Water Stone = 13 rolls = ×13), and for chance outputs about how many to expect. Off: per roll (×1).")
        .defaultValue(true)
        .visible(processorOutputs::get)
        .build());

    private final SettingGroup sgBackpacks = settings.createGroup("Backpacks");

    public final Setting<Boolean> readBackpacks = sgBackpacks.add(new BoolSetting.Builder()
        .name("read-backpacks")
        .description("Remember what's in each backpack when you open it, and count the backpacks you carry in Crafting Helper, goals (.goal) and the museum can-donate list. Works while GUI Helpers is off too.")
        .defaultValue(true)
        .build());

    public final Setting<String> backpackMenus = sgBackpacks.add(new StringSetting.Builder()
        .name("backpack-menus")
        .description("Titles of open backpack menus (regex). Recipe menus never count.")
        .defaultValue("(?i)backpack")
        .visible(readBackpacks::get)
        .build());

    public final Setting<String> accessoryMenus = sgBackpacks.add(new StringSetting.Builder()
        .name("accessory-menus")
        .description("Titles of your accessory bag menu (regex): remembered when open, for the Accessory Bag HUD element.")
        .defaultValue("(?i)accessor")
        .visible(readBackpacks::get)
        .build());

    public final Setting<Integer> backpackHudItems = sgBackpacks.add(new IntSetting.Builder()
        .name("backpack-hud-items")
        .description("Backpacks HUD element: most item lines per backpack.")
        .defaultValue(9)
        .range(1, 54)
        .sliderRange(1, 27)
        .visible(readBackpacks::get)
        .build());

    public enum BackpackHudView { Backpacks, AllTogether }

    public final Setting<Boolean> backpackHudColors = sgBackpacks.add(new BoolSetting.Builder()
        .name("backpack-hud-colors")
        .description("Backpacks HUD element: item names in their own colour (as in their hover).")
        .defaultValue(true)
        .visible(readBackpacks::get)
        .build());

    public final Setting<BackpackHudView> backpackHudView = sgBackpacks.add(new meteordevelopment.meteorclient.settings.EnumSetting.Builder<BackpackHudView>()
        .name("backpack-hud-view")
        .description("Backpacks HUD element. Backpacks = each backpack and its items. AllTogether = every item you carry added up: your inventory and all your backpacks (and the ones inside them).")
        .defaultValue(BackpackHudView.Backpacks)
        .visible(readBackpacks::get)
        .build());

    public final Setting<meteordevelopment.meteorclient.utils.misc.Keybind> backpackHudSwapKey = sgBackpacks.add(new meteordevelopment.meteorclient.settings.KeybindSetting.Builder()
        .name("backpack-hud-swap-key")
        .description("Hold to show the other view (all together / per backpack) in the Backpacks HUD element.")
        .defaultValue(meteordevelopment.meteorclient.utils.misc.Keybind.none())
        .visible(readBackpacks::get)
        .build());

    public final Setting<Integer> backpackHudTotalItems = sgBackpacks.add(new IntSetting.Builder()
        .name("backpack-hud-total-items")
        .description("Backpacks HUD element, all-together view: most item lines (most first).")
        .defaultValue(20)
        .range(1, 200)
        .sliderRange(5, 60)
        .visible(readBackpacks::get)
        .build());

    public final Setting<Boolean> nestedBackpacks = sgBackpacks.add(new BoolSetting.Builder()
        .name("nested-backpacks")
        .description("Backpacks can be stored in backpacks: count the items in those too (Crafting Helper, Engineer, museum, goals), and show them in the hover preview under their own heading.")
        .defaultValue(true)
        .visible(readBackpacks::get)
        .build());

    public final Setting<Boolean> backpackHover = sgBackpacks.add(new BoolSetting.Builder()
        .name("backpack-hover-contents")
        .description("Hovering a backpack shows what was in it the last time you opened it: its items as icons, with its slots used and how long ago that was.")
        .defaultValue(true)
        .visible(readBackpacks::get)
        .build());

    public final Setting<Integer> backpackHoverColumns = sgBackpacks.add(new IntSetting.Builder()
        .name("backpack-hover-columns")
        .description("Items per row in the hover preview.")
        .defaultValue(9)
        .range(1, 18)
        .sliderRange(3, 12)
        .visible(() -> readBackpacks.get() && backpackHover.get())
        .build());

    public enum PreviewShow { Always, OnKeypress }

    public final Setting<PreviewShow> backpackHoverShow = sgBackpacks.add(new EnumSetting.Builder<PreviewShow>()
        .name("backpack-hover-show")
        .description("Always = every time you hover a backpack. OnKeypress = only while backpack-hover-key is held (Hold) or after pressing it (Toggle).")
        .defaultValue(PreviewShow.Always)
        .visible(() -> readBackpacks.get() && backpackHover.get())
        .build());

    public final Setting<Keybind> backpackHoverKey = sgBackpacks.add(new KeybindSetting.Builder()
        .name("backpack-hover-key")
        .description("Key for OnKeypress. Works with menus open.")
        .defaultValue(Keybind.none())
        .visible(() -> readBackpacks.get() && backpackHover.get() && backpackHoverShow.get() == PreviewShow.OnKeypress)
        .build());

    public final Setting<ItemInfo.KeyMode> backpackHoverKeyMode = sgBackpacks.add(new EnumSetting.Builder<ItemInfo.KeyMode>()
        .name("backpack-hover-key-mode")
        .description("Hold = only while the key is down. Toggle = press to show, press again to hide.")
        .defaultValue(ItemInfo.KeyMode.Hold)
        .visible(() -> readBackpacks.get() && backpackHover.get() && backpackHoverShow.get() == PreviewShow.OnKeypress)
        .build());

    private boolean previewToggled, previewKeyWasDown;

    private boolean previewKeyDown() {
        Keybind k = backpackHoverKey.get();
        if (k == null || !k.isSet() || mc.gui.screen() instanceof net.minecraft.client.gui.screens.ChatScreen) return false;
        return k.isKey() ? com.mojang.blaze3d.platform.InputConstants.isKeyDown(k.getValue()) : k.isPressed();
    }

    /** The preview is wanted right now (backpack-hover-show). */
    private boolean previewShown() {
        if (backpackHoverShow.get() == PreviewShow.Always) return true;
        return backpackHoverKeyMode.get() == ItemInfo.KeyMode.Hold ? previewKeyDown() : previewToggled;
    }

    public final Setting<Boolean> backpackHoverBackgrounds = sgBackpacks.add(new BoolSetting.Builder()
        .name("backpack-hover-backgrounds")
        .description("Item Info's rarity background (and frames) behind each item in the hover preview, like in menus.")
        .defaultValue(true)
        .visible(() -> readBackpacks.get() && backpackHover.get())
        .build());

    @EventHandler(priority = meteordevelopment.orbit.EventPriority.HIGH)
    private void onBackpackTooltip(meteordevelopment.meteorclient.events.render.TooltipDataEvent event) {
        if (event.tooltipData != null || event.itemStack == null || !readBackpacks.get() || !backpackHover.get() || !previewShown()) return;
        var t = com.sacdj.reachthrough.Backpacks.hoverTooltip(event.itemStack, backpackHoverColumns.get());
        if (t != null) event.tooltipData = t;
    }

    public final Setting<Boolean> accessoryEffects = sgBackpacks.add(new BoolSetting.Builder()
        .name("accessory-effects")
        .description("Accessory Bag HUD element: show what each accessory does (its lore), not just its name and points.")
        .defaultValue(true)
        .visible(readBackpacks::get)
        .build());

    // ---- search bar

    private final SettingGroup sgSearch = settings.createGroup("Search Bar");

    public final Setting<Boolean> searchBar = sgSearch.add(new BoolSetting.Builder()
        .name("search-bar")
        .description("A search bar above menus like the crafting book: what doesn't match is greyed out.")
        .defaultValue(true)
        .build());

    public final Setting<String> searchMenus = sgSearch.add(new StringSetting.Builder()
        .name("search-menus")
        .description("Menu titles that get the search bar (regex). The Crafting Menu and Viewing Recipe menus never do.")
        .defaultValue("(?i)recipe|book")
        .visible(searchBar::get)
        .build());

    public final Setting<Boolean> searchLore = sgSearch.add(new BoolSetting.Builder()
        .name("search-lore")
        .description("Also match the item's lore, not just its name.")
        .defaultValue(false)
        .visible(searchBar::get)
        .build());

    public final Setting<String> searchKeepButtons = sgSearch.add(new StringSetting.Builder()
        .name("search-keep-buttons")
        .description("Items whose name matches this (regex) are menu buttons - page arrows, back, close: never greyed out, framed in gold.")
        .defaultValue("(?i)page|next|previous|\\bprev\\b|\\bback\\b|close|return|[\u2190\u2192\u00AB\u00BB\u25C0\u25B6]")
        .visible(searchBar::get)
        .build());

    public final Setting<Boolean> keepSearch = sgSearch.add(new BoolSetting.Builder()
        .name("keep-search")
        .description("Keep what you typed when the menu is closed and opened again, or you go to another search menu (also the keep button on the bar). Off: it's forgotten when the menu closes.")
        .defaultValue(true)
        .visible(searchBar::get)
        .build());

    public final Setting<Boolean> keepClickedSearch = sgSearch.add(new BoolSetting.Builder()
        .name("keep-clicked-search")
        .description("Text put in the bar by clicking a ghost item in the Crafting Menu is kept like typed text (keep-search). Off: it's forgotten when the menu closes, even with keep-search on (typing in the bar makes it yours).")
        .defaultValue(false)
        .visible(searchBar::get)
        .build());

    public final Setting<Boolean> keepOnPageFlip = sgSearch.add(new BoolSetting.Builder()
        .name("keep-on-page-flip")
        .description("Keep the search when you flip to another page of the same menu, even with keep-search off.")
        .defaultValue(true)
        .visible(searchBar::get)
        .build());

    public final Setting<Boolean> inventorySearch = sgSearch.add(new BoolSetting.Builder()
        .name("inventory-search")
        .description("The search bar in your own inventory (E): items that don't match are greyed out.")
        .defaultValue(true)
        .visible(searchBar::get)
        .build());

    public final Setting<Boolean> searchAllMenus = sgSearch.add(new BoolSetting.Builder()
        .name("search-all-menus")
        .description("The search bar in every menu (chests, backpacks, shops, the processor, enchanting...), searching your own items in it too. Recipe menus (search-menus) only search the menu unless recipe-menus-search-yours is on.")
        .defaultValue(true)
        .visible(searchBar::get)
        .build());

    public final Setting<Boolean> recipeMenusSearchYours = sgSearch.add(new BoolSetting.Builder()
        .name("recipe-menus-search-yours")
        .description("In recipe / book menus (search-menus) the search bar greys out your own items too, not just the menu's.")
        .defaultValue(false)
        .visible(searchBar::get)
        .build());

    public final Setting<Boolean> searchBackpacks = sgSearch.add(new BoolSetting.Builder()
        .name("search-backpacks")
        .description("A backpack matches when something remembered inside it does (read-backpacks), and the count shows how many are in backpacks.")
        .defaultValue(true)
        .visible(searchBar::get)
        .build());

    public final Setting<Boolean> searchIds = sgSearch.add(new BoolSetting.Builder()
        .name("search-ids-and-tags")
        .description("Also match the item's id (perfect_ruby) and DiamondFire's small-caps tags as plain text, so \"material\", \"processable\" or \"tool\" work.")
        .defaultValue(true)
        .visible(searchBar::get)
        .build());

    public final Setting<Boolean> ctrlF = sgSearch.add(new BoolSetting.Builder()
        .name("ctrl-f-search")
        .description("Ctrl+F in a menu with a search bar jumps into it.")
        .defaultValue(true)
        .visible(searchBar::get)
        .build());

    public final Setting<Boolean> focusSearch = sgSearch.add(new BoolSetting.Builder()
        .name("focus-search-on-open")
        .description("Start typing in the search bar straight away when a search menu opens (click elsewhere, Enter or Escape to stop).")
        .defaultValue(false)
        .visible(searchBar::get)
        .build());

    // ---- recipe trees: your own recipes, over the ones learned from the recipe menus

    private final SettingGroup sgTrees = settings.createGroup("Recipe Trees");

    public final Setting<java.util.List<String>> recipeOverrides = sgTrees.add(new meteordevelopment.meteorclient.settings.StringListSetting.Builder()
        .name("recipe-overrides")
        .description("Your own recipes, used instead of the learned ones by goals (Progression), item worth and the Crafting Helper. One per line: "
            + "\"Steel Ingot = 3 Iron Ingot, 4 Coal, 2 Anthracite\" (makes 1), \"Glue x2 = Bone, Raw Resin\" (makes 2), "
            + "\"Wood = none\" (a raw material: its tree stops there), \"Glue = #2\" (use the 2nd recipe seen for it, see .recipe Glue). Or use .recipe set / reset.")
        .defaultValue(new java.util.ArrayList<>())
        .build());

    // ---- keys: each one switches one helper on / off (in menus too)

    private final SettingGroup sgKeys = settings.createGroup("Toggle Keys");

    private final Setting<Keybind> keyMenuTotal = key("menu-total-key", "Turns the menu total (sell value) on / off.");
    private final Setting<Keybind> keyMenuPurse = key("menu-purse-key", "Turns the purse line in sell menus on / off.");
    private final Setting<Keybind> keyShopPurse = key("shop-purse-key", "Turns the purse in shops on / off.");
    private final Setting<Keybind> keyCrafting = key("crafting-helper-key", "Turns the whole Crafting Helper on / off.");
    private final Setting<Keybind> keyGhosts = key("ghost-items-key", "Turns the Crafting Helper's ghost items on / off.");
    private final Setting<Keybind> keyIngredients = key("ingredients-key", "Turns the Crafting Helper's ingredient list on / off.");
    private final Setting<Keybind> keySearch = key("search-bar-key", "Turns the search bar on / off.");
    private final Setting<Keybind> keyProcessor = key("processor-outputs-key", "Turns the Processor Outputs panel on / off.");

    private Setting<Keybind> key(String name, String desc) {
        return sgKeys.add(new KeybindSetting.Builder().name(name).description(desc).defaultValue(Keybind.none()).build());
    }

    private record Toggle(Setting<Keybind> key, Setting<Boolean> target, String label) {}

    private java.util.List<Toggle> toggles() {
        return java.util.List.of(
            new Toggle(keyMenuTotal, menuTotal, "Menu Total"),
            new Toggle(keyMenuPurse, menuPurse, "Menu Purse"),
            new Toggle(keyShopPurse, shopPurse, "Purse in Shops"),
            new Toggle(keyCrafting, craftingHelper, "Crafting Helper"),
            new Toggle(keyGhosts, ghosts, "Ghost Items"),
            new Toggle(keyIngredients, showIngredients, "Ingredients"),
            new Toggle(keySearch, searchBar, "Search Bar"),
            new Toggle(keyProcessor, processorOutputs, "Processor Outputs"));
    }

    private final java.util.Set<Setting<Keybind>> down = new java.util.HashSet<>();
    private static String flash;
    private static long flashAt;

    private void flip(Toggle t) {
        t.target().set(!t.target().get());
        flash = t.label() + (t.target().get() ? ": ON" : ": OFF");
        flashAt = System.currentTimeMillis();
        if (mc.gui.screen() == null) Notices.info(this, "%s %s", t.label(), t.target().get() ? "\u00A7aon" : "\u00A7coff");
        if ((t.target() == craftingHelper || t.target() == searchBar) && mc.gui.screen() != null) mc.gui.screen().resize(mc.gui.screen().width, mc.gui.screen().height); // add / drop its widgets
    }

    /** From AbstractContainerScreenMixin keyPressed: a toggle key pressed in a menu. True = used. */
    public static boolean onKeyPressed(net.minecraft.client.input.KeyEvent event) {
        GuiHelpers g = active();
        if (g == null) return false;
        for (Toggle t : g.toggles()) {
            Keybind k = t.key().get();
            if (k.isSet() && k.isKey() && k.matches(event)) { g.flip(t); return true; }
        }
        return false;
    }

    /** From AbstractContainerScreenMixin mouseClicked: a toggle bound to a mouse button, in a menu. True = used. */
    public static boolean onMouseClicked(net.minecraft.client.input.MouseButtonInfo button) {
        GuiHelpers g = active();
        if (g == null) return false;
        for (Toggle t : g.toggles()) {
            Keybind k = t.key().get();
            if (k.isSet() && !k.isKey() && k.matches(button)) { g.flip(t); return true; }
        }
        return false;
    }

    /** Draws "Menu Total: OFF" for a moment after a toggle key, at the top of the screen. */
    public static void drawFlash(net.minecraft.client.gui.GuiGraphicsExtractor g, net.minecraft.client.gui.Font font, int screenWidth) {
        if (flash == null) return;
        long age = System.currentTimeMillis() - flashAt;
        if (age > 1500) { flash = null; return; }
        int a = age < 1100 ? 255 : (int) (255 * (1500 - age) / 400.0);
        if (a < 8) return;
        int w = font.width(flash) + 12, x = (screenWidth - w) / 2, y = 6;
        boolean on = flash.endsWith("ON");
        g.fill(x, y, x + w, y + 16, (a * 0xE0 / 255) << 24 | 0x141821);
        g.fill(x, y, x + 2, y + 16, (a << 24) | (on ? 0x6BE675 : 0xFF5A5A));
        g.text(font, flash, x + 7, y + 4, (a << 24) | 0xF0F3FA, false);
    }

    private static GuiHelpers instance;

    public GuiHelpers() {
        super(ReachThroughAddon.CATEGORY, "gui-helpers",
            "Menu helpers: sell value / purse totals in menus and shops, and the Crafting Helper (saved recipes shown in the Crafting Menu grid).");
        title = "GUI Helpers";
        instance = this;
    }

    /** The module, on or off (settings are always readable). */
    public static GuiHelpers s() {
        if (instance == null) {
            Modules m = Modules.get();
            if (m != null) instance = m.get(GuiHelpers.class);
        }
        return instance;
    }

    /** The module if it's switched on, else null. */
    public static GuiHelpers active() {
        GuiHelpers g = s();
        return g != null && g.isActive() ? g : null;
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        boolean pd = previewKeyDown(); // backpack preview Toggle key (checked every tick, menus open or not)
        if (pd && !previewKeyWasDown) previewToggled = !previewToggled;
        previewKeyWasDown = pd;
        if (craftingHelper.get()) SavedRecipes.INSTANCE.onTick(event);
        BrainTier.tick();
        // toggle keys outside menus (in menus the key goes through onKeyPressed / onMouseClicked)
        boolean free = mc.gui.screen() == null;
        for (Toggle t : toggles()) {
            Keybind k = t.key().get();
            boolean pressed = free && k.isSet() && k.isPressed();
            if (pressed && down.add(t.key())) flip(t);
            else if (!pressed) down.remove(t.key());
        }
    }

    /**
     * Once per install: copy the old settings over - Item Info's "Menu Total" group and the Saved Recipes module's
     * settings (and whether it was on) - from the modules.nbt the previous version wrote. Read-only on that file.
     */
    public static void migrate() {
        GuiHelpers g = s();
        if (g == null) return;
        Path autoOff = FabricLoader.getInstance().getGameDir().resolve("mining-master").resolve("crafting-auto-save-off");
        if (!Files.exists(autoOff)) {
            try {
                Files.createDirectories(autoOff.getParent());
                Files.writeString(autoOff, "Crafting Helper auto-save-viewed was switched off once (recipes are saved with the Save button).\n");
                g.autoSave.set(false);
            } catch (java.io.IOException ignored) {}
        }
        Path marker = FabricLoader.getInstance().getGameDir().resolve("mining-master").resolve("gui-helpers-migrated");
        if (Files.exists(marker)) return;
        try {
            Files.createDirectories(marker.getParent());
            Files.writeString(marker, "Item Info's Menu Total and Saved Recipes settings were copied into GUI Helpers once.\n");
        } catch (java.io.IOException e) {
            return;
        }
        Path file = FabricLoader.getInstance().getConfigDir().resolve("asteroid").resolve("modules.nbt");
        if (!Files.exists(file)) return;
        try {
            CompoundTag root = NbtIo.read(file);
            if (root == null) return;
            ListTag mods = root.getListOrEmpty("modules");
            for (int i = 0; i < mods.size(); i++) {
                CompoundTag mod = mods.getCompoundOrEmpty(i);
                String name = mod.getStringOr("name", "");
                ListTag groups = mod.getCompoundOrEmpty("settings").getListOrEmpty("groups");
                if (name.equals("item-info")) {
                    for (int j = 0; j < groups.size(); j++) {
                        CompoundTag grp = groups.getCompoundOrEmpty(j);
                        if (grp.getStringOr("name", "").equals("Menu Total")) g.sgMenuTotal.fromTag(grp);
                    }
                } else if (name.equals("saved-recipes")) {
                    for (int j = 0; j < groups.size(); j++) g.sgCraft.fromTag(groups.getCompoundOrEmpty(j));
                    g.craftingHelper.set(mod.getBooleanOr("active", true));
                }
            }
            LoggerFactory.getLogger("Mining Master").info("GUI Helpers: copied the old Menu Total / Saved Recipes settings");
        } catch (Exception e) {
            LoggerFactory.getLogger("Mining Master").warn("GUI Helpers: couldn't read the old settings", e);
        }
    }
}
