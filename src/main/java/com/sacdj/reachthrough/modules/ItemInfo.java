package com.sacdj.reachthrough.modules;

import com.mojang.blaze3d.platform.InputConstants;
import com.sacdj.reachthrough.ReachThroughAddon;
import com.sacdj.reachthrough.hud.StatusHud;
import meteordevelopment.meteorclient.events.game.ItemStackTooltipEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.ColorSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.KeybindSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.StringListSetting;
import meteordevelopment.meteorclient.settings.StringSetting;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.WeakHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Item Info, after Skyblocker and VL+'s ItemInfo. Every mark on an item icon (rarity, value, processable,
 * enchant, modifier, category, museum, your own lore rules), the slot tint, the frames and every tooltip section
 * has its own display mode: Always / OnKeypress (hold or toggle a key) / Off - plus position (9 anchors + line),
 * scale, alpha and colour mode (item colour, custom, rainbow, gradient, flashing, hue shift, by value).
 * DiamondFire data comes from the hypercube:* tags under PublicBukkitValues.
 */
@Works(Works.Where.MiningMasters)
public class ItemInfo extends Module {
    public enum Display { Always, OnKeypress, Off }
    public enum KeyMode { Hold, Toggle }
    public enum Anchor { TopLeft, TopCenter, TopRight, MiddleLeft, Center, MiddleRight, BottomLeft, BottomCenter, BottomRight }
    public enum ColorMode { ItemColor, Custom, Rainbow, Gradient, Flashing, HueShift, ByValue }
    public enum RarityText { Letter, Number, Short, Name }
    public enum ValueOf { Stack, Each }
    public enum ValueFormat { Short, Full }
    public enum EnchantText { Symbol, Short, SymbolAndLevel, SymbolAndCount, SymbolAndTotal, SymbolCountAndTotal }
    public enum BgSource { RarityOnly, RarityOrNameColor }
    public enum WhileHeld { Show, HideOnHeldItem, HideEverywhere }

    /** Set by the container screen mixin while it draws the item on your cursor. */
    public static boolean drawingCarried;

    private final Map<ItemStack, Cached> cache = new WeakHashMap<>();

    private static double now() { return System.currentTimeMillis() / 1000.0; }

    // ------------------------------------------------------------------ keys

    private boolean keyDown(Keybind k) {
        if (k == null || !k.isSet()) return false;
        if (mc.gui.screen() instanceof net.minecraft.client.gui.screens.ChatScreen) return false;
        if (k.isKey()) return InputConstants.isKeyDown(k.getValue());
        return k.isPressed();
    }

    /** Hold/toggle state for one key setting. */
    private final class KeyState {
        boolean toggled, wasDown;

        boolean active(Keybind k, KeyMode mode) {
            boolean down = keyDown(k);
            if (down && !wasDown) toggled = !toggled;
            wasDown = down;
            return mode == KeyMode.Hold ? down : toggled;
        }
    }

    // ------------------------------------------------------------------ one display element

    /** A mark/tint with its own settings group: display, key, key mode, (position, scale), alpha, colour. */
    private final class Element {
        final String id;
        final SettingGroup group;
        final Setting<Display> display;
        final Setting<Keybind> key;
        final Setting<KeyMode> keyMode;
        final Setting<Boolean> onlyNew;
        Setting<Anchor> anchor;
        Setting<Integer> line;
        Setting<Double> scale;
        final Setting<Integer> alpha;
        final Setting<ColorMode> colorMode;
        final Setting<SettingColor> color, color2;
        final Setting<Double> speed;
        final KeyState state = new KeyState();

        Element(String groupName, String id, String what, Display d, boolean positioned, Anchor a, int ln, ColorMode cm, SettingColor c, SettingColor c2, int defAlpha) {
            this.id = id;
            group = settings.createGroup(groupName);
            elements.add(this);
            display = group.add(new EnumSetting.Builder<Display>()
                .name(id + "-display")
                .description(what + " Always, OnKeypress (see " + id + "-key) or Off.")
                .defaultValue(d)
                .build());
            key = group.add(new KeybindSetting.Builder()
                .name(id + "-key")
                .description("Key for OnKeypress. Works with menus open; ignored while typing in chat.")
                .defaultValue(Keybind.none())
                .visible(() -> display.get() == Display.OnKeypress)
                .build());
            keyMode = group.add(new EnumSetting.Builder<KeyMode>()
                .name(id + "-key-mode")
                .description("Hold = only while the key is down. Toggle = press to show, press again to hide.")
                .defaultValue(KeyMode.Hold)
                .visible(() -> display.get() == Display.OnKeypress)
                .build());
            onlyNew = group.add(new BoolSetting.Builder()
                .name(id + "-only-new")
                .description("Only on items you picked up recently (see the New Items group).")
                .defaultValue(false)
                .visible(this::on)
                .build());
            if (positioned) {
                anchor = group.add(new EnumSetting.Builder<Anchor>()
                    .name(id + "-anchor")
                    .description("Where on the 16x16 icon it sits.")
                    .defaultValue(a)
                    .visible(this::on)
                    .build());
                line = group.add(new IntSetting.Builder()
                    .name(id + "-line")
                    .description("Line offset from the anchor (stack several marks in one corner: 0, 1, 2...).")
                    .defaultValue(ln)
                    .range(0, 4)
                    .sliderRange(0, 3)
                    .visible(this::on)
                    .build());
                scale = group.add(new DoubleSetting.Builder()
                    .name(id + "-scale")
                    .description("Text size (ignored with override-all-scale).")
                    .defaultValue(0.5)
                    .range(0.25, 1.5)
                    .sliderRange(0.3, 1)
                    .visible(this::on)
                    .build());
            }
            alpha = group.add(new IntSetting.Builder()
                .name(id + "-alpha")
                .description("Opacity 0-255 (ignored with override-all-alpha).")
                .defaultValue(defAlpha)
                .range(0, 255)
                .sliderRange(0, 255)
                .visible(this::on)
                .build());
            colorMode = group.add(new EnumSetting.Builder<ColorMode>()
                .name(id + "-color-mode")
                .description("ItemColor = the item's rarity/name colour. Rainbow / Gradient (between both colours) / Flashing (swaps both) / HueShift (cycles the item colour) are animated. ByValue only means something for the value mark.")
                .defaultValue(cm)
                .visible(this::on)
                .build());
            color = group.add(new ColorSetting.Builder()
                .name(id + "-color")
                .description("Custom colour (also the first Gradient/Flashing colour).")
                .defaultValue(c)
                .visible(() -> on() && (colorMode.get() == ColorMode.Custom || colorMode.get() == ColorMode.Gradient || colorMode.get() == ColorMode.Flashing))
                .build());
            color2 = group.add(new ColorSetting.Builder()
                .name(id + "-color-2")
                .description("Second Gradient/Flashing colour.")
                .defaultValue(c2)
                .visible(() -> on() && (colorMode.get() == ColorMode.Gradient || colorMode.get() == ColorMode.Flashing))
                .build());
            speed = group.add(new DoubleSetting.Builder()
                .name(id + "-speed")
                .description("Animation speed (cycles per second).")
                .defaultValue(0.5)
                .range(0.05, 5)
                .sliderRange(0.1, 3)
                .visible(() -> on() && colorMode.get().ordinal() >= ColorMode.Rainbow.ordinal() && colorMode.get() != ColorMode.ByValue)
                .build());
        }

        boolean on() { return display.get() != Display.Off; }

        boolean shown() {
            if (onlyNew.get() && !fresh) return false;
            if (drawingMenuSlot && !menuShows(id)) return false;
            if (forcedOn(display.get())) return true;
            return switch (display.get()) {
                case Always -> true;
                case Off -> false;
                case OnKeypress -> state.active(key.get(), keyMode.get());
            };
        }

        int alpha() { return overrideAlpha.get() ? overrideAlphaValue.get() : alpha.get(); }

        float scale() { return overrideScale.get() ? overrideScaleValue.get().floatValue() : scale == null ? 0.5f : scale.get().floatValue(); }

        int rgb(Integer itemColor, Integer byValue) {
            double t = now() * speed.get();
            int base = itemColor != null ? itemColor : color.get().getPacked() & 0xFFFFFF;
            return switch (colorMode.get()) {
                case ItemColor -> base;
                case Custom -> color.get().getPacked() & 0xFFFFFF;
                case Rainbow -> java.awt.Color.HSBtoRGB((float) (t % 1), 0.75f, 1f) & 0xFFFFFF;
                case Gradient -> lerp(color.get().getPacked(), color2.get().getPacked(), (Math.sin(t * Math.PI * 2) + 1) / 2);
                case Flashing -> ((t % 1) < 0.5 ? color.get().getPacked() : color2.get().getPacked()) & 0xFFFFFF;
                case HueShift -> {
                    float[] hsb = java.awt.Color.RGBtoHSB((base >> 16) & 255, (base >> 8) & 255, base & 255, null);
                    yield java.awt.Color.HSBtoRGB((float) ((hsb[0] + t) % 1), Math.max(hsb[1], 0.5f), Math.max(hsb[2], 0.8f)) & 0xFFFFFF;
                }
                case ByValue -> byValue != null ? byValue : color.get().getPacked() & 0xFFFFFF;
            };
        }

        int argb(Integer itemColor, Integer byValue) { return (alpha() << 24) | rgb(itemColor, byValue); }
    }

    private static int lerp(int a, int b, double f) {
        int r = (int) (((a >> 16) & 255) + (((b >> 16) & 255) - ((a >> 16) & 255)) * f);
        int g = (int) (((a >> 8) & 255) + (((b >> 8) & 255) - ((a >> 8) & 255)) * f);
        int bl = (int) ((a & 255) + ((b & 255) - (a & 255)) * f);
        return (r << 16) | (g << 8) | bl;
    }

    // ------------------------------------------------------------------ General

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    /** Every mark / tint (filled in by the Element constructor), for only-new. */
    private final List<Element> elements = new ArrayList<>();
    /** While drawing one item: is it new (picked up recently)? Elements with only-new hide when it isn't. */
    private boolean fresh = true;

    public enum ShowAllAffects { Everything, OnKeypressOnly }

    private final Setting<Keybind> showAllKey = sgGeneral.add(new KeybindSetting.Builder()
        .name("show-all-key")
        .description("Turns every mark, tint and tooltip section on at once while held / until pressed again.")
        .defaultValue(Keybind.none())
        .build());

    private final Setting<KeyMode> showAllMode = sgGeneral.add(new EnumSetting.Builder<KeyMode>()
        .name("show-all-key-mode")
        .description("Hold = only while the key is down. Toggle = press to turn all on, press again to go back.")
        .defaultValue(KeyMode.Hold)
        .build());

    private final Setting<ShowAllAffects> showAllAffects = sgGeneral.add(new EnumSetting.Builder<ShowAllAffects>()
        .name("show-all-affects")
        .description("Everything = also things set to Off. OnKeypressOnly = just the things set to OnKeypress (as if each one's key were pressed).")
        .defaultValue(ShowAllAffects.Everything)
        .build());

    private final KeyState showAllState = new KeyState();

    /** The show-all key is active, and forces something with this display mode on. */
    private boolean forcedOn(Display d) {
        if (d == Display.Always) return false;
        if (d == Display.Off && showAllAffects.get() == ShowAllAffects.OnKeypressOnly) return false;
        return showAllKey.get().isSet() && showAllState.active(showAllKey.get(), showAllMode.get());
    }

    private final Setting<Boolean> inContainers = sgGeneral.add(new BoolSetting.Builder()
        .name("in-menus")
        .description("Marks and tints in inventories, chests and other menus. Off = none in any menu (hotbar and HUD are separate).")
        .defaultValue(true)
        .build());

    public enum MenuFilter { AllMenus, OnlyListed, AllExceptListed }

    private final Setting<MenuFilter> menuFilter = sgGeneral.add(new EnumSetting.Builder<MenuFilter>()
        .name("menu-filter")
        .description("Which menus get marks and tints: all of them, only the menus in menu-titles, or every menu except those.")
        .defaultValue(MenuFilter.AllMenus)
        .visible(inContainers::get)
        .build());

    private final Setting<List<String>> menuTitles = sgGeneral.add(new StringListSetting.Builder()
        .name("menu-titles")
        .description("Menus for menu-filter, one per line, matched against the menu's title (any part of it, case ignored; regex works too). Your own inventory is \"Inventory\". E.g. Processor, Crafting Menu, Collection.")
        .defaultValue(new ArrayList<>())
        .visible(() -> inContainers.get() && menuFilter.get() != MenuFilter.AllMenus)
        .build());

    private final Setting<List<String>> menuRules = sgGeneral.add(new StringListSetting.Builder()
        .name("menu-rules")
        .description("Which marks show in which menu, one rule per line: <menu title> = <marks>. The title is any part of it (case ignored, regex works; your own inventory is \"Inventory\"); the first rule that matches wins. Marks are their ids (rarity, value, processable, enchant, modifier, acc-slots, artifact-number, backpack-number, upgrade-points, museum-progress, hermit-score, category, background, frame, museum, museum-frame, custom). "
            + "\"Enchant = enchant value\" = only those, \"Recipe = -rarity -value\" = all but those, \"Processor = none\" = no marks there. Menus no rule matches show everything as set.")
        .defaultValue(new ArrayList<>())
        .visible(inContainers::get)
        .build());

    private String ruleKey;
    /** For the open menu: null = no rule (everything), else {only?, ids...}. */
    private boolean ruleOnly;
    private java.util.Set<String> ruleIds;

    /** The open menu's menu-rules allow this mark. */
    private boolean menuShows(String id) {
        List<String> rules = menuRules.get();
        if (rules.isEmpty()) return true;
        var scr = net.minecraft.client.Minecraft.getInstance().gui.screen();
        if (scr == null) return true;
        String title = scr instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen
            || scr instanceof net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen
            ? "Inventory" : scr.getTitle().getString().replaceAll("\\p{Cf}", "").strip();
        String key = title + "\u0000" + rules;
        if (!key.equals(ruleKey)) {
            ruleKey = key;
            ruleIds = null;
            String low = title.toLowerCase(Locale.ROOT);
            for (String line : rules) {
                int eq = line.indexOf('=');
                if (eq <= 0) continue;
                String t = line.substring(0, eq).strip();
                if (t.isEmpty()) continue;
                boolean hit = low.contains(t.toLowerCase(Locale.ROOT));
                if (!hit) try { hit = java.util.regex.Pattern.compile("(?i)" + t).matcher(title).find(); } catch (java.util.regex.PatternSyntaxException ignored) {}
                if (!hit) continue;
                java.util.Set<String> only = new java.util.HashSet<>(), hide = new java.util.HashSet<>();
                for (String tok : line.substring(eq + 1).trim().split("[\\s,]+")) {
                    String k = tok.toLowerCase(Locale.ROOT);
                    if (k.isEmpty() || k.equals("all")) continue;
                    if (k.equals("none")) { only.add("\u0000none"); continue; }
                    if (k.startsWith("-")) hide.add(k.substring(1)); else only.add(k);
                }
                ruleOnly = !only.isEmpty();
                ruleIds = ruleOnly ? only : hide;
                break;
            }
        }
        if (ruleIds == null) return true;
        return ruleOnly == ruleIds.contains(id);
    }

    /** True while a menu slot (or the item on the cursor) is being drawn: set from AbstractContainerScreenMixin. */
    public static boolean drawingMenuSlot;

    private String menuOkTitle;
    private boolean menuOkCache;

    /** Marks and tints allowed in the menu that's open now (in-menus + menu-filter). */
    private boolean menuAllowed() {
        if (!inContainers.get()) return false;
        if (menuFilter.get() == MenuFilter.AllMenus) return true;
        var scr = net.minecraft.client.Minecraft.getInstance().gui.screen();
        if (scr == null) return true;
        String title = scr instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen
            || scr instanceof net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen
            ? "Inventory" : scr.getTitle().getString().replaceAll("\\p{Cf}", "").strip();
        String key = title + "\u0000" + menuFilter.get() + "\u0000" + menuTitles.get();
        if (key.equals(menuOkTitle)) return menuOkCache;
        boolean listed = false;
        String low = title.toLowerCase(Locale.ROOT);
        for (String line : menuTitles.get()) {
            String t = line.strip();
            if (t.isEmpty()) continue;
            if (low.contains(t.toLowerCase(Locale.ROOT))) { listed = true; break; }
            try {
                if (java.util.regex.Pattern.compile("(?i)" + t).matcher(title).find()) { listed = true; break; }
            } catch (java.util.regex.PatternSyntaxException ignored) {
                // plain text only
            }
        }
        menuOkTitle = key;
        menuOkCache = menuFilter.get() == MenuFilter.OnlyListed ? listed : !listed;
        return menuOkCache;
    }

    private final Setting<Boolean> inHotbar = sgGeneral.add(new BoolSetting.Builder()
        .name("in-hotbar")
        .description("Marks and tints on your hotbar.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> inHud = sgGeneral.add(new BoolSetting.Builder()
        .name("in-hud")
        .description("Marks and tints on items in Asteroid HUD elements (armor HUD, inventory HUD...).")
        .defaultValue(true)
        .build());

    private final Setting<WhileHeld> whileHeld = sgGeneral.add(new EnumSetting.Builder<WhileHeld>()
        .name("dont-show-while-held")
        .description("While you're moving an item with the mouse: HideOnHeldItem = the item on your cursor stays plain; HideEverywhere = no marks or tints at all until you put it down; Show = always.")
        .defaultValue(WhileHeld.HideOnHeldItem)
        .build());

    /** Whether marks/tints should be skipped for the item being drawn right now. */
    private boolean hiddenWhileHeld() {
        return switch (whileHeld.get()) {
            case Show -> false;
            case HideOnHeldItem -> drawingCarried;
            case HideEverywhere -> drawingCarried || (mc.gui.screen() instanceof AbstractContainerScreen<?> scr && !scr.getMenu().getCarried().isEmpty());
        };
    }

    private final Setting<Boolean> shadow = sgGeneral.add(new BoolSetting.Builder()
        .name("text-shadow")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> textBackground = sgGeneral.add(new BoolSetting.Builder()
        .name("text-background")
        .description("A see-through box behind each mark's text so it stands out without hiding the item.")
        .defaultValue(true)
        .build());

    private final Setting<SettingColor> textBackgroundColor = sgGeneral.add(new ColorSetting.Builder()
        .name("text-background-color")
        .description("Colour and transparency (alpha) of that box.")
        .defaultValue(new SettingColor(0, 0, 0, 110))
        .visible(textBackground::get)
        .build());

    private final Setting<Integer> textBackgroundPadding = sgGeneral.add(new IntSetting.Builder()
        .name("text-background-padding")
        .description("Space around the text inside the box (in text pixels).")
        .defaultValue(1)
        .range(0, 4)
        .sliderRange(0, 3)
        .visible(textBackground::get)
        .build());

    private final Setting<Boolean> overrideScale = sgGeneral.add(new BoolSetting.Builder()
        .name("override-all-scale")
        .description("Use one size for every mark.")
        .defaultValue(false)
        .build());

    private final Setting<Double> overrideScaleValue = sgGeneral.add(new DoubleSetting.Builder()
        .name("override-scale")
        .defaultValue(0.5)
        .range(0.25, 1.5)
        .sliderRange(0.3, 1)
        .visible(overrideScale::get)
        .build());

    private final Setting<Boolean> overrideAlpha = sgGeneral.add(new BoolSetting.Builder()
        .name("override-all-alpha")
        .description("Use one opacity for every mark and tint.")
        .defaultValue(false)
        .build());

    private final Setting<Integer> overrideAlphaValue = sgGeneral.add(new IntSetting.Builder()
        .name("override-alpha")
        .defaultValue(255)
        .range(0, 255)
        .sliderRange(0, 255)
        .visible(overrideAlpha::get)
        .build());

    private final Setting<Integer> minRarity = sgGeneral.add(new IntSetting.Builder()
        .name("min-rarity")
        .description("Ignore DF items below this rarity for every mark and tint (1 Mundane, 2 Common, 3 Uncommon, 4 Rare, 5 Epic, 6 Legendary).")
        .defaultValue(1)
        .range(1, 10)
        .sliderRange(1, 7)
        .build());

    private final Setting<Integer> maxRarity = sgGeneral.add(new IntSetting.Builder()
        .name("max-rarity")
        .description("...and above this one. 10 = no upper limit (artifacts are rarity 13).")
        .defaultValue(10)
        .range(1, 10)
        .sliderRange(1, 10)
        .build());

    // ------------------------------------------------------------------ New Items

    private final SettingGroup sgNew = settings.createGroup("New Items");

    private final Setting<Integer> newSeconds = sgNew.add(new IntSetting.Builder()
        .name("new-for-seconds")
        .description("For marks with only-new on: how long an item you picked up counts as new. 0 = until you hover it.")
        .defaultValue(60)
        .range(0, 3600)
        .sliderRange(0, 600)
        .build());

    private final Setting<Boolean> newClearOnHover = sgNew.add(new BoolSetting.Builder()
        .name("new-until-hovered")
        .description("Hovering an item in your inventory makes it old right away.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> newCountMore = sgNew.add(new BoolSetting.Builder()
        .name("more-counts-as-new")
        .description("Getting more of an item you already had makes it new too (off = only kinds you didn't have).")
        .defaultValue(true)
        .build());

    // ------------------------------------------------------------------ Elements

    private final Element rarity = new Element("Rarity Mark", "rarity", "The rarity of DF items on the icon.",
        Display.Always, true, Anchor.TopLeft, 0, ColorMode.ItemColor, new SettingColor(255, 255, 255), new SettingColor(255, 170, 0), 255);

    private final Setting<RarityText> rarityText = rarity.group.add(new EnumSetting.Builder<RarityText>()
        .name("rarity-text")
        .description("Letter = your rarity-letters, Number = 4, Short = Rar, Name = Rare.")
        .defaultValue(RarityText.Letter)
        .visible(rarity::on)
        .build());

    private final Setting<String> rarityLetters = rarity.group.add(new StringSetting.Builder()
        .name("rarity-letters")
        .description("What Letter mode shows for rarity 1, 2, 3... separated by spaces (any symbols work, e.g. \u2219 \u25CB \u25CF \u2726 \u2605 \u2742).")
        .defaultValue("M C U R E L Y D S")
        .visible(() -> rarity.on() && rarityText.get() == RarityText.Letter)
        .build());

    private final Element value = new Element("Value Mark", "value", "The sell value on the icon.",
        Display.Off, true, Anchor.BottomLeft, 0, ColorMode.ByValue, new SettingColor(255, 215, 70), new SettingColor(255, 120, 0), 255);

    private final Setting<ValueOf> valueOf = value.group.add(new EnumSetting.Builder<ValueOf>()
        .name("value-of")
        .description("Stack = value x count, Each = one item.")
        .defaultValue(ValueOf.Stack)
        .visible(value::on)
        .build());

    private final Setting<ValueFormat> valueFormat = value.group.add(new EnumSetting.Builder<ValueFormat>()
        .name("value-format")
        .description("Short = 1.2k, Full = 1,200.")
        .defaultValue(ValueFormat.Short)
        .visible(value::on)
        .build());

    private final Setting<Boolean> valueCents = value.group.add(new BoolSetting.Builder()
        .name("value-cent-sign")
        .description("Add the ¢ sign.")
        .defaultValue(false)
        .visible(value::on)
        .build());

    private final Setting<Integer> valueMin = value.group.add(new IntSetting.Builder()
        .name("value-min")
        .description("Only show values of at least this much.")
        .defaultValue(0)
        .min(0)
        .sliderRange(0, 5000)
        .visible(value::on)
        .build());

    private final Setting<Integer> valueMax = value.group.add(new IntSetting.Builder()
        .name("value-max")
        .description("...and at most this much (0 = no limit).")
        .defaultValue(0)
        .min(0)
        .sliderRange(0, 100000)
        .visible(value::on)
        .build());

    private final Setting<Integer> valueLow = value.group.add(new IntSetting.Builder()
        .name("value-low")
        .description("ByValue: at or below this = low colour.")
        .defaultValue(50)
        .min(0)
        .sliderRange(0, 5000)
        .visible(() -> value.on() && value.colorMode.get() == ColorMode.ByValue)
        .build());

    private final Setting<Integer> valueMid = value.group.add(new IntSetting.Builder()
        .name("value-mid")
        .description("ByValue: the mid colour's value.")
        .defaultValue(500)
        .min(0)
        .sliderRange(0, 20000)
        .visible(() -> value.on() && value.colorMode.get() == ColorMode.ByValue)
        .build());

    private final Setting<Integer> valueHigh = value.group.add(new IntSetting.Builder()
        .name("value-high")
        .description("ByValue: at or above this = high colour.")
        .defaultValue(5000)
        .min(0)
        .sliderRange(0, 100000)
        .visible(() -> value.on() && value.colorMode.get() == ColorMode.ByValue)
        .build());

    private final Setting<SettingColor> valueLowColor = value.group.add(new ColorSetting.Builder()
        .name("value-low-color")
        .defaultValue(new SettingColor(170, 170, 170))
        .visible(() -> value.on() && value.colorMode.get() == ColorMode.ByValue)
        .build());

    private final Setting<SettingColor> valueMidColor = value.group.add(new ColorSetting.Builder()
        .name("value-mid-color")
        .defaultValue(new SettingColor(255, 215, 70))
        .visible(() -> value.on() && value.colorMode.get() == ColorMode.ByValue)
        .build());

    private final Setting<SettingColor> valueHighColor = value.group.add(new ColorSetting.Builder()
        .name("value-high-color")
        .defaultValue(new SettingColor(80, 255, 120))
        .visible(() -> value.on() && value.colorMode.get() == ColorMode.ByValue)
        .build());

    private final Element processable = new Element("Processable Mark", "processable", "A symbol on items the Processor accepts.",
        Display.Always, true, Anchor.TopRight, 0, ColorMode.Custom, new SettingColor(85, 255, 255), new SettingColor(0, 140, 255), 255);

    private final Setting<String> processableSymbol = processable.group.add(new StringSetting.Builder()
        .name("processable-symbol")
        .defaultValue("⚙")
        .visible(processable::on)
        .build());

    private final Element enchant = new Element("Enchant Mark", "enchant", "A mark on enchanted items.",
        Display.Always, true, Anchor.BottomLeft, 0, ColorMode.Custom, new SettingColor(255, 85, 255), new SettingColor(120, 80, 255), 255);

    private final Setting<EnchantText> enchantText = enchant.group.add(new EnumSetting.Builder<EnchantText>()
        .name("enchant-text")
        .description("Symbol = ✦, Short = F3 (first letter + level of each enchant), SymbolAndLevel = ✦3 (highest level), SymbolAndCount = ✦2 (how many enchants), SymbolAndTotal = ✦7 (all enchant levels added up: how much enchanting it has had), SymbolCountAndTotal = ✦2/8 (both, each in its own colour).")
        .defaultValue(EnchantText.Symbol)
        .visible(enchant::on)
        .build());

    private final Setting<String> enchantSymbol = enchant.group.add(new StringSetting.Builder()
        .name("enchant-symbol")
        .defaultValue("✦")
        .visible(() -> enchant.on() && enchantText.get() != EnchantText.Short)
        .build());

    private final Setting<SettingColor> enchantCountColor = enchant.group.add(new ColorSetting.Builder()
        .name("enchant-count-color")
        .description("Colour of the number of enchants in SymbolCountAndTotal (✦2/8: the 2).")
        .defaultValue(new SettingColor(85, 255, 255))
        .visible(() -> enchant.on() && enchantText.get() == EnchantText.SymbolCountAndTotal)
        .build());

    private final Setting<SettingColor> enchantTotalColor = enchant.group.add(new ColorSetting.Builder()
        .name("enchant-total-color")
        .description("Colour of the enchant levels added up in SymbolCountAndTotal (✦2/8: the 8).")
        .defaultValue(new SettingColor(255, 170, 0))
        .visible(() -> enchant.on() && enchantText.get() == EnchantText.SymbolCountAndTotal)
        .build());

    private final Element modifier = new Element("Modifier Mark", "modifier", "A mark on items with a modifier.",
        Display.Always, true, Anchor.BottomLeft, 1, ColorMode.Custom, new SettingColor(255, 85, 255), new SettingColor(255, 215, 70), 255);

    private final Setting<String> modifierSymbol = modifier.group.add(new StringSetting.Builder()
        .name("modifier-symbol")
        .defaultValue("★")
        .visible(modifier::on)
        .build());

    private final Element accSlots = new Element("Accessory Slots", "acc-slots", "How many accessory slots an accessory takes.",
        Display.Always, true, Anchor.BottomRight, 0, ColorMode.Custom, new SettingColor(145, 255, 222), new SettingColor(74, 153, 130), 255);

    private final Setting<String> accSlotsFormat = accSlots.group.add(new StringSetting.Builder()
        .name("acc-slots-format")
        .description("Text for the mark; {n} = the number of slots (e.g. \"{n}\u2666\", \"{n}\", \"\u2666{n}\").")
        .defaultValue("{n}\u2666")
        .visible(accSlots::on)
        .build());

    private final Element artifactNumber = new Element("Artifact Number", "artifact-number", "An artifact's number (its \"Artifact \u2116N\" lore line).",
        Display.Always, true, Anchor.BottomRight, 0, ColorMode.ItemColor, new SettingColor(116, 204, 188), new SettingColor(255, 215, 80), 255);

    private final Setting<String> artifactNumberFormat = artifactNumber.group.add(new StringSetting.Builder()
        .name("artifact-number-format")
        .description("Text for the mark; {n} = the artifact's number (e.g. \"#{n}\", \"{n}\", \"\u2116{n}\").")
        .defaultValue("#{n}")
        .visible(artifactNumber::on)
        .build());

    private final Element backpackNumber = new Element("Backpack Number", "backpack-number", "A backpack's number (its menu's \"Backpack #N\"), learned the first time you open it.",
        Display.Always, true, Anchor.BottomLeft, 0, ColorMode.Custom, new SettingColor(255, 210, 120), new SettingColor(255, 160, 60), 255);

    private final Setting<String> backpackNumberFormat = backpackNumber.group.add(new StringSetting.Builder()
        .name("backpack-number-format")
        .description("Text for the mark; {n} = the backpack's number (e.g. \"#{n}\", \"{n}\").")
        .defaultValue("#{n}")
        .visible(backpackNumber::on)
        .build());

    private final Element upgradePoints = new Element("Upgrade Points", "upgrade-points", "The museum's Upgrades item: the upgrade points you have to spend (its \"Current\" lore line).",
        Display.Always, true, Anchor.BottomRight, 0, ColorMode.Custom, new SettingColor(166, 114, 204), new SettingColor(204, 81, 118), 255);

    private final Setting<String> upgradePointsFormat = upgradePoints.group.add(new StringSetting.Builder()
        .name("upgrade-points-format")
        .description("Text for the mark; {n} = points you can spend, {total} = points earned in all (e.g. \"{n}\", \"{n}/{total}\", \"{n}\uD83E\uDDEA\").")
        .defaultValue("{n}")
        .visible(upgradePoints::on)
        .build());

    private static final Pattern UPGRADE_CURRENT = Pattern.compile("(?i)\\bcurrent:\\s*([\\d,]+)");
    private static final Pattern UPGRADE_TOTAL = Pattern.compile("(?i)\\btotal:\\s*([\\d,]+)");

    /** {current, total} from the Upgrades item's lore, or null if this isn't it. */
    private static int[] upgradePoints(ItemStack stack, ItemLore lore) {
        if (lore == null) return null;
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        boolean tagged = data != null && data.copyTag().getCompoundOrEmpty("PublicBukkitValues").contains("hypercube:upgrade-menu");
        if (!tagged && !stack.getHoverName().getString().trim().equalsIgnoreCase("Upgrades")) return null;
        int cur = -1, tot = -1;
        for (Component l : lore.lines()) {
            String t = l.getString();
            java.util.regex.Matcher mm;
            if ((mm = UPGRADE_CURRENT.matcher(t)).find()) cur = Integer.parseInt(mm.group(1).replace(",", ""));
            else if ((mm = UPGRADE_TOTAL.matcher(t)).find()) tot = Integer.parseInt(mm.group(1).replace(",", ""));
        }
        return cur < 0 ? null : new int[] {cur, tot};
    }

    private final Element museumProgress = new Element("Museum Progress", "museum-progress", "The Museum menu's Museum Progression item (the ender eye): your museum numbers on it.",
        Display.Always, true, Anchor.BottomRight, 0, ColorMode.Custom, new SettingColor(85, 255, 85), new SettingColor(255, 215, 80), 255);

    private final Setting<String> museumProgressFormat = museumProgress.group.add(new StringSetting.Builder()
        .name("museum-progress-format")
        .description("Text for the mark: {pct} = total %, {items} / {itemsTotal}, {artifacts} / {artifactsTotal} (e.g. \"{pct}%\", \"{items}/{itemsTotal}\").")
        .defaultValue("{pct}%")
        .visible(museumProgress::on)
        .build());

    private final Element hermitMark = new Element("Hermit Score", "hermit-score", "The Museum Progression item (the ender eye): your Hermit Score and Tag on it.",
        Display.Always, true, Anchor.TopLeft, 0, ColorMode.Custom, new SettingColor(203, 101, 255), new SettingColor(235, 212, 255), 255);

    private final Setting<String> hermitFormat = hermitMark.group.add(new StringSetting.Builder()
        .name("hermit-score-format")
        .description("Text for the mark: {score} = Hermit Score, {tag} = your Hermit Tag, {next} = the next tag, {need} = the score it needs, {togo} = how much more (e.g. \"{score}\", \"{tag}\", \"{score}/{need}\", \"+{togo}\").")
        .defaultValue("{score}")
        .visible(hermitMark::on)
        .build());

    private static String num(double v) { return v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.1f", v); }

    private static String museumText(String fmt, com.sacdj.reachthrough.MuseumProgress.Progress p) {
        return fmt.replace("{pct}", p.totalPct() >= 0 ? num(p.totalPct()) : "?")
            .replace("{itemsTotal}", String.valueOf(p.itemsTotal())).replace("{items}", String.valueOf(p.items()))
            .replace("{artifactsTotal}", String.valueOf(p.artifactsTotal())).replace("{artifacts}", String.valueOf(p.artifacts()));
    }

    private static String hermitText(String fmt, com.sacdj.reachthrough.MuseumProgress.Progress p) {
        return fmt.replace("{score}", String.valueOf(p.hermit())).replace("{tag}", p.hermitTag()).replace("{next}", p.nextTag())
            .replace("{need}", p.nextScore() > 0 ? String.valueOf(p.nextScore()) : "-")
            .replace("{togo}", p.nextScore() > 0 ? String.valueOf(Math.max(0, p.nextScore() - p.hermit())) : "0");
    }

    private final Element category = new Element("Category Mark", "category", "A symbol for the item's category (tool, armor...).",
        Display.Off, true, Anchor.MiddleRight, 0, ColorMode.Custom, new SettingColor(200, 200, 200), new SettingColor(255, 255, 255), 255);

    private final Setting<List<String>> categorySymbols = category.group.add(new StringListSetting.Builder()
        .name("category-symbols")
        .description("category = symbol. Category names as plain letters (the server writes them in small caps).")
        .defaultValue(new ArrayList<>(List.of("tool = ⛏", "armor = ⛨", "accessory = ◆", "utility = ✚", "material = ")))
        .visible(category::on)
        .build());

    private final Element background = new Element("Slot Background", "background", "Tint behind items in their rarity colour (like Skyblocker).",
        Display.Always, false, null, 0, ColorMode.ItemColor, new SettingColor(255, 255, 255), new SettingColor(255, 170, 0), 90);

    private final Setting<BgSource> bgSource = background.group.add(new EnumSetting.Builder<BgSource>()
        .name("background-source")
        .description("RarityOnly = only DF items with a rarity (menu buttons, glass panes etc. stay plain). RarityOrNameColor = other items use their name colour too.")
        .defaultValue(BgSource.RarityOnly)
        .visible(background::on)
        .build());

    private final Setting<String> nameColorMenus = background.group.add(new StringSetting.Builder()
        .name("name-color-menus")
        .description("RarityOnly: in menus whose title matches this regex, items without a rarity still get their name colour (e.g. the museum's collection pages). Empty = never.")
        .defaultValue("(?i)\\bcollection\\b")
        .visible(() -> background.on() && bgSource.get() == BgSource.RarityOnly)
        .build());

    private final Setting<Boolean> ignoreWhite = background.group.add(new BoolSetting.Builder()
        .name("ignore-plain-names")
        .description("Name-colour tints: none for white/grey or uncoloured names.")
        .defaultValue(true)
        .visible(background::on)
        .build());

    private final Element frame = new Element("Modifier Frame", "frame", "A frame around slots holding an item with a modifier.",
        Display.Always, false, null, 0, ColorMode.Custom, new SettingColor(255, 85, 255), new SettingColor(255, 215, 70), 230);

    private final Setting<Integer> frameThickness = frame.group.add(new IntSetting.Builder()
        .name("frame-thickness")
        .defaultValue(1)
        .range(1, 3)
        .sliderRange(1, 3)
        .visible(frame::on)
        .build());

    // ------------------------------------------------------------------ Museum

    private final Element museum = new Element("Museum", "museum", "Items you haven't put in the museum yet: a mark on the icon.",
        Display.Always, true, Anchor.TopRight, 1, ColorMode.Flashing, new SettingColor(255, 70, 70), new SettingColor(255, 200, 60), 255);

    private final Setting<String> museumSymbol = museum.group.add(new StringSetting.Builder()
        .name("museum-symbol")
        .description("Any text or symbol.")
        .defaultValue("\u2302")
        .visible(museum::on)
        .build());

    private final Element museumFrame = new Element("Museum Frame", "museum-frame", "Items you haven't put in the museum yet: a frame around the slot.",
        Display.Off, false, null, 0, ColorMode.Flashing, new SettingColor(255, 70, 70), new SettingColor(255, 200, 60), 200);

    private final SettingGroup sgWorth = settings.createGroup("Gear Worth");

    private final Setting<Boolean> gearWorth = sgWorth.add(new BoolSetting.Builder()
        .name("gear-worth")
        .description("Items with no sell value of their own (pickaxes, armour, accessories...) get a worth: what their recipe costs - materials plus the item it upgrades, all the way down - plus their enchants and modifiers below. Shown on the tooltip and the value mark. Material values are learned from every item you see; recipes from the recipe menus.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> gearInTotals = sgWorth.add(new BoolSetting.Builder()
        .name("count-gear-in-totals")
        .description("Add gear worth to the inventory and menu totals (Money HUD, menu total, Discord status). Off = totals only count what sells.")
        .defaultValue(false)
        .visible(gearWorth::get)
        .build());

    private final Setting<List<String>> enchantValues = sgWorth.add(new StringListSetting.Builder()
        .name("enchant-values")
        .description("What an enchant adds per level: \"fortune = 250\" (the name as in the item data, e.g. fortune). Unlisted enchants add nothing.")
        .defaultValue(new ArrayList<>())
        .visible(gearWorth::get)
        .build());

    private final Setting<Boolean> learnedEnchantWorth = sgWorth.add(new BoolSetting.Builder()
        .name("learned-enchant-worth")
        .description("Enchants without an enchant-values rule are worth what their levels cost: the materials learned at the enchanting table (open an enchant's menu to learn its next level), level 1 up to the item's level.")
        .defaultValue(true)
        .visible(gearWorth::get)
        .build());

    private final Setting<Boolean> enhanceWorth = sgWorth.add(new BoolSetting.Builder()
        .name("tier-upgrade-worth")
        .description("Add the tier upgrades an item has had (hypercube:enhanced): the worth of the item each tier used up, from enhance-items or learned when a tool you carry goes up a tier.")
        .defaultValue(true)
        .visible(gearWorth::get)
        .build());

    private final Setting<List<String>> enhanceItems = sgWorth.add(new StringListSetting.Builder()
        .name("enhance-items")
        .description("The item each tier upgrade uses up: \"tier = item\", e.g. 1 = Mana Catalyst. Tiers not listed use what was learned in game.")
        .defaultValue(new ArrayList<>(List.of("1 = Mana Catalyst")))
        .visible(() -> gearWorth.get() && enhanceWorth.get())
        .build());

    private final Setting<List<String>> modifierValues = sgWorth.add(new StringListSetting.Builder()
        .name("modifier-values")
        .description("What a modifier adds: \"regex = value\", checked against each modifier line Item Info finds (see Detection). First match per modifier counts.")
        .defaultValue(new ArrayList<>())
        .visible(gearWorth::get)
        .build());

    private final SettingGroup sgMuseum = settings.createGroup("Museum Index");

    private final Setting<Boolean> museumIndex = sgMuseum.add(new BoolSetting.Builder()
        .name("index-when-in-museum-gui")
        .description("While a menu whose title matches museum-title-regex is open (the collection pages, e.g. Valley Mine Collection), remember which items it shows as discovered and which as undiscovered, and which collection they're in. Only items it listed as undiscovered get marked - so tools, utilities etc. never do. Flip through every page of each collection once. Saved per server.")
        .defaultValue(true)
        .build());

    private final Setting<String> museumTitle = sgMuseum.add(new StringSetting.Builder()
        .name("museum-title-regex")
        .defaultValue("(?i)\\bcollection\\b")
        .visible(museumIndex::get)
        .build());

    private final Setting<String> museumMissing = sgMuseum.add(new StringSetting.Builder()
        .name("museum-missing-regex")
        .description("A lore line matching this = not in the museum yet.")
        .defaultValue("(?i)\u274C|undiscovered")
        .visible(museumIndex::get)
        .build());

    private final Setting<String> museumDone = sgMuseum.add(new StringSetting.Builder()
        .name("museum-donated-regex")
        .description("A lore line matching this = already in the museum.")
        .defaultValue("(?i)\u2714|discovered!")
        .visible(museumIndex::get)
        .build());

    private final Setting<Boolean> museumArtifacts = sgMuseum.add(new BoolSetting.Builder()
        .name("artifacts-count-as-missing")
        .description("An artifact (an item with the hypercube:artifact tag) that the collection pages never listed as in the museum is marked as not in the museum yet. The pages don't name the artifacts you haven't found, so they would otherwise never be marked. Needs the collection pages flipped through once.")
        .defaultValue(true)
        .visible(museumIndex::get)
        .build());

    private final Setting<String> museumSubmitted = sgMuseum.add(new StringSetting.Builder()
        .name("museum-submitted-regex")
        .description("The server's chat message when you redeem an item into the museum; group 1 = the item name. That item is marked as in the museum right away. Empty = off.")
        .defaultValue("^\\W*Successfully Submitted (.+?) to the Museum\\.?\\s*$")
        .build());

    private final Setting<Boolean> museumAlert = sgMuseum.add(new BoolSetting.Builder()
        .name("museum-chat-alert")
        .description("Say in chat when an item you haven't donated lands in your inventory (once per item per session).")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> museumToast = sgMuseum.add(new BoolSetting.Builder()
        .name("museum-toast")
        .description("Show a toast (popup in the corner, with the item's icon) when an item you haven't donated lands in your inventory (once per item per session).")
        .defaultValue(true)
        .build());

    private final Setting<Integer> museumToastSeconds = sgMuseum.add(new IntSetting.Builder()
        .name("museum-toast-seconds")
        .description("How long the toast stays up.")
        .defaultValue(5)
        .range(1, 30)
        .sliderRange(1, 15)
        .visible(museumToast::get)
        .build());

    private final Setting<Boolean> museumAlertSound = sgMuseum.add(new BoolSetting.Builder()
        .name("museum-alert-sound")
        .defaultValue(true)
        .visible(() -> museumAlert.get() || museumToast.get())
        .build());

    // ------------------------------------------------------------------ Custom lore badges

    private final Element custom = new Element("Custom Badges", "custom", "Your own lore-regex badges (badge-rules).",
        Display.Always, false, null, 0, ColorMode.Custom, new SettingColor(255, 255, 255), new SettingColor(255, 170, 0), 255);

    private final Setting<List<String>> badgeRules = custom.group.add(new StringListSetting.Builder()
        .name("badge-rules")
        .description("One rule per line: \"regex ; text ; anchor ; colour\". The regex is tried on the name and every lore line; text can use $1, $2. "
            + "anchor = TL, TC, TR, ML, C, MR, BL, BC, BR (or the full name, e.g. BottomRight). Colour = #RRGGBB, a name, or \"item\".")
        .defaultValue(new ArrayList<>())
        .onChanged(v -> cache.clear())
        .visible(custom::on)
        .build());

    private final Setting<Double> customScale = custom.group.add(new DoubleSetting.Builder()
        .name("custom-scale")
        .defaultValue(0.5)
        .range(0.25, 1.5)
        .sliderRange(0.3, 1)
        .visible(custom::on)
        .build());

    // ------------------------------------------------------------------ Tooltip

    private final SettingGroup sgTooltip = settings.createGroup("Tooltip");

    private final Setting<Keybind> tooltipKey = sgTooltip.add(new KeybindSetting.Builder()
        .name("tooltip-key")
        .description("Key for every tooltip section set to OnKeypress.")
        .defaultValue(Keybind.fromKey(InputConstants.getKey("key.keyboard.left.shift")))
        .build());

    private final Setting<KeyMode> tooltipKeyMode = sgTooltip.add(new EnumSetting.Builder<KeyMode>()
        .name("tooltip-key-mode")
        .defaultValue(KeyMode.Hold)
        .build());

    private final Setting<Boolean> keyHint = sgTooltip.add(new BoolSetting.Builder()
        .name("key-hint")
        .description("Show \"Hold <key> for more\" when OnKeypress sections are hidden.")
        .defaultValue(true)
        .build());

    private final Setting<Display> tSummary = tip("summary", "Rarity (with number) and category.", Display.Always);
    private final Setting<Display> tValue = tip("value", "Value per item and for the stack.", Display.Always);
    private final Setting<Display> tProcessing = tip("processing", "Processor outputs with their real odds and the process time.", Display.Always);

    private final Setting<Boolean> processingIcons = sgTooltip.add(new BoolSetting.Builder()
        .name("processing-output-icons")
        .description("Under the processing lines, show what each output looks like (its item icon, with the odds under it). Outputs you've never seen show \"?\".")
        .defaultValue(true)
        .visible(() -> tProcessing.get() != Display.Off)
        .build());
    private final Setting<Boolean> revealHidden = sgTooltip.add(new BoolSetting.Builder()
        .name("reveal-hidden-outputs")
        .description("Name the processing outputs the server shows as ??? (they're in the item's data).")
        .defaultValue(true)
        .visible(() -> tProcessing.get() != Display.Off)
        .build());
    private final Setting<Display> tEnchants = tip("enchants", "Enchants with levels.", Display.Always);
    private final Setting<Display> tModifiers = tip("modifiers", "Modifiers.", Display.Always);
    private final Setting<Display> tMuseum = tip("museum", "Whether it's in the museum yet.", Display.Always);
    private final Setting<Display> tStats = tip("other-stats", "Other hypercube stats (headlamp, power, speed...).", Display.Always);
    private final Setting<Display> tTotals = tip("totals", "Your inventory's total worth (and the open menu's).", Display.Off);
    private final Setting<Display> tDurability = tip("durability", "Durability as numbers.", Display.OnKeypress);
    private final Setting<Display> tId = tip("item-id", "Item id and model.", Display.OnKeypress);
    private final Setting<Display> tCustomData = tip("custom-data", "Raw custom data, key = value.", Display.OnKeypress);
    private final Setting<Integer> customDataLines = sgTooltip.add(new IntSetting.Builder()
        .name("custom-data-max-lines")
        .defaultValue(12)
        .range(1, 60)
        .sliderRange(1, 30)
        .visible(() -> tCustomData.get() != Display.Off)
        .build());
    private final Setting<Display> tComponents = tip("component-list", "Names of every data component that differs from the plain item.", Display.Off);

    private Setting<Display> tip(String id, String what, Display d) {
        return sgTooltip.add(new EnumSetting.Builder<Display>()
            .name("tooltip-" + id)
            .description(what + " Always / OnKeypress (tooltip-key) / Off.")
            .defaultValue(d)
            .build());
    }

    private final KeyState tooltipState = new KeyState();

    // ------------------------------------------------------------------ Find Same Items

    public enum FindMatch { SameName, Exact, SameItemType }

    private final SettingGroup sgFind = settings.createGroup("Find Same Items");

    private final Setting<Display> findDisplay = sgFind.add(new EnumSetting.Builder<Display>()
        .name("find-same")
        .description("Hover an item in a menu to highlight every other stack of it. Always = whenever you hover. OnKeypress = only with find-key. Off = never.")
        .defaultValue(Display.OnKeypress)
        .build());

    private final Setting<Keybind> findKey = sgFind.add(new KeybindSetting.Builder()
        .name("find-key")
        .description("Key for OnKeypress.")
        .defaultValue(Keybind.fromKey(InputConstants.getKey("key.keyboard.left.alt")))
        .visible(() -> findDisplay.get() == Display.OnKeypress)
        .build());

    private final Setting<KeyMode> findKeyMode = sgFind.add(new EnumSetting.Builder<KeyMode>()
        .name("find-key-mode")
        .description("Hold = while the key is held. Toggle = press once to turn it on, again to turn it off.")
        .defaultValue(KeyMode.Hold)
        .visible(() -> findDisplay.get() == Display.OnKeypress)
        .build());

    private final Setting<FindMatch> findMatch = sgFind.add(new EnumSetting.Builder<FindMatch>()
        .name("match")
        .description("SameName = same item with the same name (best for server items that share a base item). Exact = identical item data. SameItemType = any item of the same Minecraft type.")
        .defaultValue(FindMatch.SameName)
        .visible(() -> findDisplay.get() != Display.Off)
        .build());

    private final Setting<Boolean> findCarried = sgFind.add(new BoolSetting.Builder()
        .name("use-cursor-item")
        .description("While you carry an item on the cursor, find that one (so you can see where to drop it).")
        .defaultValue(true)
        .visible(() -> findDisplay.get() != Display.Off)
        .build());

    private final Setting<Boolean> findOnlyInventory = sgFind.add(new BoolSetting.Builder()
        .name("only-your-inventory")
        .description("Only highlight slots of your own inventory, not the open chest/menu.")
        .defaultValue(false)
        .visible(() -> findDisplay.get() != Display.Off)
        .build());

    private final Setting<Boolean> findSkipHovered = sgFind.add(new BoolSetting.Builder()
        .name("skip-hovered-slot")
        .description("Don't highlight the slot you're hovering itself, only the others.")
        .defaultValue(false)
        .visible(() -> findDisplay.get() != Display.Off)
        .build());

    private final Setting<SettingColor> findColor = sgFind.add(new ColorSetting.Builder()
        .name("highlight-color")
        .defaultValue(new SettingColor(255, 220, 60, 90))
        .visible(() -> findDisplay.get() != Display.Off)
        .build());

    private final Setting<SettingColor> findFrameColor = sgFind.add(new ColorSetting.Builder()
        .name("frame-color")
        .description("Frame around matching slots (alpha 0 = no frame).")
        .defaultValue(new SettingColor(255, 220, 60, 230))
        .visible(() -> findDisplay.get() != Display.Off)
        .build());

    private final Setting<Boolean> findTooltip = sgFind.add(new BoolSetting.Builder()
        .name("count-in-tooltip")
        .description("Add \"You have N in M slots\" to the hovered item's tooltip while finding.")
        .defaultValue(true)
        .visible(() -> findDisplay.get() != Display.Off)
        .build());

    private final KeyState findState = new KeyState();
    /** Evaluated once per tick (so Toggle sees each key press once). */
    private boolean findOn;
    private ItemStack findRef = ItemStack.EMPTY;
    private Slot findHovered;
    private long findRefAt;

    private void tickFind() {
        boolean byKey = findState.active(findKey.get(), findKeyMode.get()); // always read, so Toggle keeps count
        findOn = forcedOn(findDisplay.get()) || switch (findDisplay.get()) {
            case Always -> true;
            case Off -> false;
            case OnKeypress -> byKey;
        };
    }

    private boolean sameAs(ItemStack ref, ItemStack s) {
        if (s.isEmpty() || ref.isEmpty() || !s.is(ref.getItem())) return false;
        return switch (findMatch.get()) {
            case SameItemType -> true;
            case Exact -> ItemStack.isSameItemSameComponents(ref, s);
            case SameName -> ref.getHoverName().getString().equals(s.getHoverName().getString());
        };
    }

    /** What we're finding this frame: the cursor item, else the hovered slot's item (refreshed at most every 15 ms). */
    private ItemStack findRef() {
        long now = System.nanoTime();
        if (now - findRefAt < 15_000_000L) return findRef;
        findRefAt = now;
        findRef = ItemStack.EMPTY;
        findHovered = null;
        if (!isActive() || !findOn || !(mc.gui.screen() instanceof AbstractContainerScreen<?> scr)) return findRef;
        ItemStack carried = scr.getMenu().getCarried();
        if (findCarried.get() && !carried.isEmpty()) {
            findRef = carried;
            return findRef;
        }
        Slot h = ((com.sacdj.reachthrough.mixin.AbstractContainerScreenAccessor) scr).reachthrough$hoveredSlot();
        if (h != null && h.hasItem()) {
            findRef = h.getItem();
            findHovered = h;
        }
        return findRef;
    }

    /** Called for every slot while a menu draws (before the item). */
    private void drawFind(GuiGraphicsExtractor g, Slot slot) {
        ItemStack ref = findRef();
        if (ref.isEmpty() || !slot.hasItem()) return;
        if (findOnlyInventory.get() && !(slot.container instanceof net.minecraft.world.entity.player.Inventory)) return;
        if (findSkipHovered.get() && slot == findHovered) return;
        if (!sameAs(ref, slot.getItem())) return;
        g.fill(slot.x, slot.y, slot.x + 16, slot.y + 16, findColor.get().getPacked());
        if (findFrameColor.get().a > 0) drawFrame(g, slot.x, slot.y, 1, findFrameColor.get().getPacked());
    }

    /** {items, slots} matching this stack in the open menu (or just your inventory). */
    private int[] findCount(ItemStack ref) {
        int items = 0, slots = 0;
        if (mc.gui.screen() instanceof AbstractContainerScreen<?> scr) {
            for (Slot sl : scr.getMenu().slots) {
                if (findOnlyInventory.get() && !(sl.container instanceof net.minecraft.world.entity.player.Inventory)) continue;
                if (sl.hasItem() && sameAs(ref, sl.getItem())) { items += sl.getItem().getCount(); slots++; }
            }
        } else if (mc.player != null) {
            var inv = mc.player.getInventory();
            for (int i = 0; i < inv.getContainerSize(); i++) {
                ItemStack st = inv.getItem(i);
                if (sameAs(ref, st)) { items += st.getCount(); slots++; }
            }
        }
        return new int[] {items, slots};
    }

    // ------------------------------------------------------------------ Detection

    private final SettingGroup sgDetect = settings.createGroup("Detection");

    private final Setting<List<String>> modifierKeys = sgDetect.add(new StringListSetting.Builder()
        .name("modifier-keys")
        .description("A hypercube:<key> whose name contains one of these counts as a modifier.")
        .defaultValue(new ArrayList<>(List.of("modifier", "reforge", "prefix", "attribute", "gem", "upgrade", "star")))
        .onChanged(v -> cache.clear())
        .build());

    private final Setting<String> modifierLore = sgDetect.add(new StringSetting.Builder()
        .name("modifier-lore-regex")
        .description("Or: a lore line matching this regex marks a modifier (empty = off).")
        .defaultValue("(?i)^\\s*(modifiers?|reforge[d]?)\\b")
        .onChanged(v -> cache.clear())
        .build());

    /** Processor Bars, merged in from its old module: adds the "Processor Bars" / "Processor Matching" groups. */
    final ProcessorBars processorBars = new ProcessorBars(settings, this::isActive);

    public ItemInfo() {
        super(ReachThroughAddon.CATEGORY, "item-info", "Item info like Skyblocker / VL+: rarity, value, processing, enchant, modifier and museum marks, rarity tints and tooltip data - each Always / on a key / Off.");
    }

    // ================================================================== Museum index

    private final Set<String> donated = new TreeSet<>(), missing = new TreeSet<>();
    /** Item -> the museum collection (mine) it's listed in, when known. */
    private final Map<String, String> museumCollection = new java.util.HashMap<>();
    private final Set<String> alerted = new HashSet<>();
    private String museumServer = null;
    private int museumTicks;
    private boolean museumDirty;

    /** The museum pages carry no item data, so items are matched by their plain name. */
    private static String museumKey(ItemStack stack) {
        String n = stack.getHoverName().getString().trim().toLowerCase(Locale.ROOT);
        return n.isEmpty() ? null : n;
    }

    private Path museumFile(String server) {
        return FabricLoader.getInstance().getGameDir().resolve("mining-master").resolve("museum").resolve(server.replaceAll("[^A-Za-z0-9._-]", "_") + ".txt");
    }

    private String serverKey() {
        return mc.getCurrentServer() != null ? mc.getCurrentServer().ip.trim().toLowerCase(Locale.ROOT) : "singleplayer";
    }

    private void loadMuseum() {
        String server = serverKey();
        if (server.equals(museumServer)) return;
        saveMuseum();
        museumServer = server;
        donated.clear();
        missing.clear();
        museumCollection.clear();
        alerted.clear();
        try {
            Path f = museumFile(server);
            if (Files.exists(f)) for (String l : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                if (l.length() < 2) continue;
                // "+name" or "+name<TAB>collection"
                String[] parts = l.substring(1).split("\t", 2);
                String k = parts[0].trim();
                if (l.charAt(0) == '+') donated.add(k);
                else if (l.charAt(0) == '-') missing.add(k);
                else continue;
                if (parts.length == 2 && !parts[1].isBlank()) museumCollection.put(k, parts[1].trim());
            }
        } catch (Exception ignored) {}
    }

    private void saveMuseum() {
        if (!museumDirty || museumServer == null) return;
        museumDirty = false;
        try {
            Path f = museumFile(museumServer);
            Files.createDirectories(f.getParent());
            List<String> out = new ArrayList<>();
            out.add("# Item Info museum index: + in the museum, - not yet. Item names, lower case, then a tab and the collection if known.");
            for (String d : donated) out.add("+" + d + collectionSuffix(d));
            for (String d : missing) out.add("-" + d + collectionSuffix(d));
            Files.write(f, out, StandardCharsets.UTF_8);
        } catch (Exception ignored) {}
    }

    private String collectionSuffix(String k) {
        String c = museumCollection.get(k);
        return c == null ? "" : "\t" + c;
    }

    /** Per collection: {in the museum, not yet}, for the items whose collection is known. Insertion-ordered by name. */
    public Map<String, int[]> museumByCollection() {
        loadMuseum();
        Map<String, int[]> out = new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (String d : donated) { String c = museumCollection.get(d); if (c != null) out.computeIfAbsent(c, x -> new int[2])[0]++; }
        for (String d : missing) { String c = museumCollection.get(d); if (c != null) out.computeIfAbsent(c, x -> new int[2])[1]++; }
        return out;
    }

    /** Museum index items with no known collection: {donated, missing}. */
    public int[] museumUncategorized() {
        loadMuseum();
        int[] out = new int[2];
        for (String d : donated) if (!museumCollection.containsKey(d)) out[0]++;
        for (String d : missing) if (!museumCollection.containsKey(d)) out[1]++;
        return out;
    }

    /** For the museum HUD: this item is listed as not in the museum yet. */
    public boolean museumMissing(ItemStack stack) {
        loadMuseum();
        return notInMuseum(stack);
    }

    /** The museum pages listed this item as undiscovered. */
    private boolean notInMuseum(ItemStack stack) {
        if (missing.isEmpty() && donated.isEmpty()) return false;
        String k = museumKey(stack);
        if (k == null) return false;
        if (missing.contains(k)) return true;
        // Undiscovered artifacts aren't named on the pages: an artifact that isn't listed as donated is missing.
        if (!museumArtifacts.get() || donated.isEmpty() || donated.contains(k)) return false;
        Df d = cached(stack).df;
        return d != null && d.artifact;
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.player == null) return;
        tickFind();
        if (anyOnlyNew()) com.sacdj.reachthrough.NewItems.tick(newSeconds.get() * 1000L, newCountMore.get(), newClearOnHover.get());
        com.sacdj.reachthrough.ItemWorth.tick();
        com.sacdj.reachthrough.ItemLooks.tick();
        loadMuseum();
        if (++museumTicks % 10 != 0) return;

        if (museumIndex.get() && mc.gui.screen() instanceof AbstractContainerScreen<?> scr && matches(museumTitle.get(), scr.getTitle().getString())) {
            Pattern miss = compile(museumMissing.get()), done = compile(museumDone.get());
            String col = com.sacdj.reachthrough.MuseumProgress.currentCollection(scr.getTitle().getString());
            var pinv = mc.player.getInventory();
            for (Slot sl : scr.getMenu().slots) {
                if (sl.container == pinv || !sl.hasItem()) continue;
                ItemStack st = sl.getItem();
                String k = museumKey(st);
                if (k == null) continue;
                boolean listed = false;
                if (miss != null && loreMatches(st, miss)) {
                    if (missing.add(k) | donated.remove(k)) museumDirty = true;
                    listed = true;
                } else if (done != null && loreMatches(st, done)) {
                    if (donated.add(k) | missing.remove(k)) museumDirty = true;
                    listed = true;
                }
                if (listed && col != null && !col.equals(museumCollection.put(k, col))) museumDirty = true;
            }
            if (museumDirty) saveMuseum();
        }

        if ((museumAlert.get() || museumToast.get()) && !(missing.isEmpty() && donated.isEmpty())) {
            var pinv = mc.player.getInventory();
            for (int i = 0; i < pinv.getContainerSize(); i++) {
                ItemStack st = pinv.getItem(i);
                if (st.isEmpty() || !notInMuseum(st)) continue;
                if (!alerted.add(museumKey(st))) continue;
                if (museumAlert.get()) info(Component.literal("Not in the museum yet: ").withStyle(ChatFormatting.RED).append(st.getHoverName().copy()));
                if (museumToast.get()) {
                    Df d = cached(st).df;
                    // the whole stack, so the toast shows the item's resource-pack texture/model (DF items are re-skinned sticks, scutes...)
                    com.sacdj.reachthrough.ItemToast.show("Not in the museum yet",
                        st.getHoverName().getString() + (d != null && d.artifact ? " (artifact)" : ""), st, museumToastSeconds.get() * 1000L);
                }
                if (museumAlertSound.get()) mc.player.playSound(net.minecraft.sounds.SoundEvents.NOTE_BLOCK_BELL.value(), 0.8f, 1.4f);
            }
        }
    }

    /** Processor outputs as item icons in the tooltip. */
    @EventHandler
    private void onTooltipData(meteordevelopment.meteorclient.events.render.TooltipDataEvent event) {
        if (event.tooltipData != null || event.itemStack == null || !processingIcons.get() || !tipShown(tProcessing)) return;
        Df d = cached(event.itemStack).df;
        if (d == null || d.outputs.isEmpty()) return;
        List<com.sacdj.reachthrough.tooltip.OutputsTooltip.Cell> cells = new ArrayList<>();
        for (String[] o : d.outputs) {
            double n = parse(o[2]);
            boolean hidden = n > 1 && !revealHidden.get();
            ItemStack look = hidden ? null : com.sacdj.reachthrough.ItemLooks.get(o[0]);
            int count = (int) Math.max(1, Math.round(parse(o[1])));
            if (look != null && count > 1) look = look.copyWithCount(count);
            String label = n <= 1 ? "100%" : pct(100 / n);
            cells.add(new com.sacdj.reachthrough.tooltip.OutputsTooltip.Cell(look, label, n <= 1 ? 0xFFAAAAAA : 0xFFFF55FF));
        }
        event.tooltipData = new com.sacdj.reachthrough.tooltip.OutputsTooltip(cells);
    }

    /** "Successfully Submitted X to the Museum." -> X is in the museum now. */
    @EventHandler
    private void onMuseumChat(meteordevelopment.meteorclient.events.game.ReceiveMessageEvent event) {
        Pattern p = compile(museumSubmitted.get());
        if (p == null || event.getMessage() == null) return;
        java.util.regex.Matcher m = p.matcher(event.getMessage().getString());
        if (!m.find() || m.groupCount() < 1 || m.group(1) == null) return;
        String k = m.group(1).trim().toLowerCase(Locale.ROOT);
        if (k.isEmpty()) return;
        loadMuseum();
        if (donated.add(k) | missing.remove(k)) {
            museumDirty = true;
            saveMuseum();
        }
    }

    @Override
    public void onDeactivate() {
        saveMuseum();
        processorBars.onDeactivate();
    }

    private static boolean loreMatches(ItemStack st, Pattern p) {
        ItemLore lore = st.get(DataComponents.LORE);
        if (lore == null) return false;
        for (Component l : lore.lines()) if (p.matcher(l.getString()).find()) return true;
        return false;
    }

    private static Pattern compile(String regex) {
        if (regex == null || regex.isBlank()) return null;
        try {
            return Pattern.compile(regex);
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean matches(String regex, String text) {
        Pattern p = compile(regex);
        return p != null && p.matcher(text).find();
    }

    /** Number of items in the museum index for this server (for the .museum command). */
    public int[] museumCounts() { loadMuseum(); return new int[] {donated.size(), missing.size()}; }

    public void museumClear() {
        loadMuseum();
        donated.clear();
        missing.clear();
        museumCollection.clear();
        alerted.clear();
        museumDirty = true;
        saveMuseum();
    }

    // ================================================================== Tooltip

    private boolean tipShown(Setting<Display> s) {
        if (forcedOn(s.get())) return true;
        return switch (s.get()) {
            case Always -> true;
            case Off -> false;
            case OnKeypress -> tooltipState.active(tooltipKey.get(), tooltipKeyMode.get());
        };
    }

    @EventHandler
    private void onTooltip(ItemStackTooltipEvent event) {
        ItemStack stack = event.itemStack();
        if (stack.isEmpty()) return;
        Cached c = cached(stack);
        Df d = c.df;
        boolean hiddenByKey = false;
        if (findOn && findTooltip.get()) {
            int[] n = findCount(stack);
            if (n[1] > 0) event.appendEnd(Component.literal("⌕ You have " + n[0] + " in " + n[1] + (n[1] == 1 ? " slot" : " slots")).withStyle(ChatFormatting.YELLOW));
        }
        ChatFormatting k = ChatFormatting.DARK_GRAY, v = ChatFormatting.GRAY;

        for (Setting<Display> s : List.of(tSummary, tValue, tProcessing, tEnchants, tModifiers, tMuseum, tStats, tTotals, tDurability, tId, tCustomData, tComponents)) {
            if (s.get() == Display.OnKeypress && !tipShown(s)) hiddenByKey = true;
        }

        if (d != null) {
            int rc = d.color != null ? d.color : 0xAAAAAA;
            if (tipShown(tSummary)) {
                event.appendEnd(Component.literal("▸ ").withStyle(k)
                    .append(Component.literal(rarityName(d.rarity) + " (" + d.rarity + ")").withStyle(st -> st.withColor(rc)))
                    .append(Component.literal(d.category.isEmpty() ? "" : "  " + d.category).withStyle(v))
                    .append(Component.literal(d.accSlots > 0 ? "  " + trim(d.accSlots) + "\u2666 slot" + (d.accSlots == 1 ? "" : "s") : "").withStyle(st -> st.withColor(0x91FFDE))));
            }
            if (d.value > 0 && tipShown(tValue)) {
                String s = "Value: " + money(d.value);
                if (stack.getCount() > 1) s += " ×" + stack.getCount() + " = " + money(d.value * stack.getCount());
                event.appendEnd(Component.literal("▸ " + s).withStyle(ChatFormatting.GOLD));
            }
            GearWorth gw = tipShown(tValue) ? gearWorth(stack, d) : null;
            if (gw != null) {
                String s = "Worth: " + (gw.missing().isEmpty() ? "" : "≥ ") + money(gw.total());
                if (gw.recipe() > 0 && gw.extras() > 0) s += " (recipe " + money(gw.recipe()) + " + enchants/modifiers/tiers " + money(gw.extras()) + ")";
                else if (gw.recipe() > 0) s += " (recipe)";
                else s += " (enchants/modifiers)";
                if (stack.getCount() > 1) s += " ×" + stack.getCount() + " = " + money(gw.total() * stack.getCount());
                event.appendEnd(Component.literal("▸ " + s).withStyle(ChatFormatting.GOLD));
                if (!gw.missing().isEmpty()) {
                    List<String> miss = gw.missing();
                    String list = String.join(", ", miss.subList(0, Math.min(5, miss.size()))) + (miss.size() > 5 ? " +" + (miss.size() - 5) : "");
                    event.appendEnd(Component.literal("   no value known yet: " + list).withStyle(ChatFormatting.DARK_GRAY));
                }
            }
            if (!d.outputs.isEmpty() && tipShown(tProcessing)) {
                String head = "⚙ Processing";
                if (d.time > 0) {
                    int outs = stack.getCount() / 5;
                    head += ": " + trim(d.time) + "s per output";
                    if (outs > 0) head += ", this stack " + outs + " out in " + clock(d.time * outs);
                }
                event.appendEnd(Component.literal(head).withStyle(ChatFormatting.AQUA));
                for (String[] o : d.outputs) {
                    double n = parse(o[2]);
                    boolean hidden = n > 1;
                    MutableComponent l = Component.empty();
                    l.append(Component.literal(" ∙ ").withStyle(ChatFormatting.DARK_AQUA));
                    l.append(Component.literal(hidden && !revealHidden.get() ? "???" : pretty(o[0])).withStyle(hidden ? ChatFormatting.LIGHT_PURPLE : ChatFormatting.WHITE));
                    if (!"1".equals(o[1])) l.append(Component.literal(" ×" + o[1]).withStyle(v));
                    l.append(Component.literal(" ⁃ " + (n <= 1 ? "always" : "1 in " + trim(n) + " (" + pct(100 / n) + ")")).withStyle(v));
                    event.appendEnd(l);
                }
            }
            if (!d.enchants.isEmpty() && tipShown(tEnchants)) {
                List<String> names = new ArrayList<>();
                for (String[] e : d.enchants) names.add(pretty(e[0]) + (e[1].isEmpty() ? "" : " " + roman(e[1])));
                event.appendEnd(Component.literal("✦ Enchants: " + String.join(", ", names)).withStyle(ChatFormatting.LIGHT_PURPLE));
            }
            if (tipShown(tModifiers)) for (String mod : d.modifiers) event.appendEnd(Component.literal("★ Modifier: " + mod).withStyle(ChatFormatting.LIGHT_PURPLE));
            if (tipShown(tMuseum)) {
                String key = museumKey(stack);
                if (notInMuseum(stack)) event.appendEnd(Component.literal("! Not in the museum yet").withStyle(ChatFormatting.RED));
                else if (key != null && donated.contains(key)) event.appendEnd(Component.literal("✔ In the museum").withStyle(ChatFormatting.DARK_GREEN));
            }
            if (tipShown(tStats)) for (String stat : d.stats) event.appendEnd(Component.literal("▸ " + stat).withStyle(ChatFormatting.DARK_AQUA));
        }
        if (tipShown(tTotals)) {
            double[] t = totals();
            event.appendEnd(Component.literal("Σ Inventory " + money(t[0]) + (t[1] >= 0 ? "  ∙  Menu " + money(t[1]) : "")).withStyle(ChatFormatting.YELLOW));
        }
        if (stack.isDamageableItem() && tipShown(tDurability)) {
            int max = stack.getMaxDamage();
            event.appendEnd(line("Durability: ", (max - stack.getDamageValue()) + " / " + max, k, v));
        }
        if (tipShown(tId)) {
            event.appendEnd(line("Id: ", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), k, v));
            var model = stack.get(DataComponents.ITEM_MODEL);
            if (model != null && !model.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()))) event.appendEnd(line("Model: ", model.toString(), k, v));
        }
        if (tipShown(tCustomData)) {
            CustomData data = stack.get(DataComponents.CUSTOM_DATA);
            if (data != null && !data.isEmpty()) {
                List<String> lines = new ArrayList<>();
                flatten("", data.copyTag(), lines);
                int max = customDataLines.get();
                event.appendEnd(Component.literal("Custom data:").withStyle(k));
                for (int i = 0; i < Math.min(max, lines.size()); i++) event.appendEnd(Component.literal(" " + lines.get(i)).withStyle(v));
                if (lines.size() > max) event.appendEnd(Component.literal(" ... " + (lines.size() - max) + " more").withStyle(k));
            }
        }
        if (tipShown(tComponents)) {
            List<String> names = new ArrayList<>();
            var split = stack.getComponentsPatch().split();
            for (var tc : split.added()) {
                var id = BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(tc.type());
                if (id != null) names.add(id.getPath());
            }
            for (var type : split.removed()) {
                var id = BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(type);
                if (id != null) names.add(id.getPath() + " (removed)");
            }
            if (!names.isEmpty()) event.appendEnd(line("Components: ", String.join(", ", names), k, v));
        }
        if (hiddenByKey && keyHint.get() && tooltipKey.get().isSet()) {
            // Same key as a Toggle show-all key: a single press shows it all, so say Press.
            boolean showAllToggles = showAllMode.get() == KeyMode.Toggle && showAllKey.get().isSet()
                && showAllKey.get().toString().equals(tooltipKey.get().toString());
            String verb = tooltipKeyMode.get() == KeyMode.Toggle || showAllToggles ? "Press " : "Hold ";
            event.appendEnd(Component.literal(verb + tooltipKey.get() + " for more").withStyle(ChatFormatting.DARK_GRAY));
        }
    }

    private static Component line(String key, String value, ChatFormatting k, ChatFormatting v) {
        return Component.literal(key).withStyle(k).append(Component.literal(value).withStyle(v));
    }

    private static void flatten(String prefix, CompoundTag tag, List<String> out) {
        for (String key : tag.keySet()) {
            var t = tag.get(key);
            String name = prefix.isEmpty() ? key : prefix + "." + key;
            if (t instanceof CompoundTag c) flatten(name, c, out);
            else {
                String s = t == null ? "null" : t.toString();
                if (s.length() > 60) s = s.substring(0, 57) + "...";
                out.add(name + " = " + s);
            }
        }
    }

    // ================================================================== Drawing

    private static ItemInfo instance() {
        Modules mods = Modules.get();
        return mods == null ? null : mods.get(ItemInfo.class);
    }

    /** Sell-menu total. Called from extractLabels, so (0,0) is the menu's top-left corner. */
    public static void drawMenuTotal(GuiGraphicsExtractor g, Font font, AbstractContainerScreen<?> scr, int imageWidth, int imageHeight, int titleY) {
        ItemInfo ii = instance();
        if (ii == null || GuiHelpers.active() == null || ii.mc.player == null) return;
        if (!matches(GuiHelpers.s().menuTotalRegex.get(), scr.getTitle().getString())) {
            drawShopPurse(ii, g, font, scr, imageWidth, imageHeight);
            return;
        }
        if (!GuiHelpers.s().menuTotal.get() && !GuiHelpers.s().menuPurse.get()) return;
        double total = 0;
        int items = 0, stacks = 0;
        var pinv = ii.mc.player.getInventory();
        for (Slot sl : scr.getMenu().slots) {
            if (sl.container == pinv || !sl.hasItem()) continue;
            double v = ii.valueOf(sl.getItem());
            if (v <= 0) continue;
            total += v * sl.getItem().getCount();
            items += sl.getItem().getCount();
            stacks++;
        }
        // Lines from the menu outwards: [0] sits next to the menu, [1] one row further away.
        java.util.List<String> texts = new java.util.ArrayList<>();
        java.util.List<Integer> colors = new java.util.ArrayList<>();
        boolean totalShown = GuiHelpers.s().menuTotal.get() && !(total <= 0 && GuiHelpers.s().menuTotalHideEmpty.get());
        if (totalShown) {
            texts.add(GuiHelpers.s().menuTotalFormat.get().replace("{total}", money(total)).replace("{short}", shortMoney(total))
                .replace("{items}", Integer.toString(items)).replace("{stacks}", Integer.toString(stacks)));
            colors.add(GuiHelpers.s().menuTotalColor.get().getPacked());
        }
        if (GuiHelpers.s().menuPurse.get()) {
            Double purse = com.sacdj.reachthrough.Purse.read(GuiHelpers.s().menuPurseLabel.get(), com.sacdj.reachthrough.Purse.Source.Both);
            String text = purse == null ? "Purse: not found (set menu-purse-label)"
                : GuiHelpers.s().menuPurseFormat.get().replace("{purse}", money(purse)).replace("{short}", shortMoney(purse))
                    .replace("{after}", money(purse + total)).replace("{aftershort}", shortMoney(purse + total));
            texts.add(text);
            colors.add(GuiHelpers.s().menuPurseColor.get().getPacked());
        }
        GuiHelpers.TotalPos pos = GuiHelpers.s().menuTotalPos.get();
        int row = font.lineHeight + 4;
        for (int i = 0; i < texts.size(); i++) {
            String text = texts.get(i);
            int w = font.width(text);
            int x, y;
            boolean titleRow = pos == GuiHelpers.TotalPos.TitleRow && i == 0 && totalShown;
            if (titleRow) { x = imageWidth - 8 - w; y = titleY; }
            else if (pos == GuiHelpers.TotalPos.Below) { x = (imageWidth - w) / 2; y = imageHeight + 4 + i * row; }
            else {
                x = (imageWidth - w) / 2; y = com.sacdj.reachthrough.MenuStack.above(font.lineHeight + 2) + 2; // above the search bar / earlier lines
            }
            if (!titleRow) g.fill(x - 3, y - 2, x + w + 3, y + font.lineHeight, 0xB0000000);
            g.text(font, text, x, y, colors.get(i), true);
        }
    }

    private static final Pattern MONEY = Pattern.compile("(\\d[\\d,]*(?:\\.\\d+)?)\\s*([kKmM]?)\\s*\u00A2");
    private static Object shopScreen;
    private static boolean shopIs;
    private static long shopCheckedAt;

    /** The price on an item (first price-lore-regex line's \u00A2 amount), or -1. */
    private double price(ItemStack st, Pattern p) {
        if (p == null || st.isEmpty()) return -1;
        ItemLore lore = st.get(DataComponents.LORE);
        if (lore == null) return -1;
        for (Component l : lore.lines()) {
            String t = l.getString();
            if (!p.matcher(t).find()) continue;
            Matcher m = MONEY.matcher(t);
            if (!m.find()) continue;
            try {
                double v = Double.parseDouble(m.group(1).replace(",", ""));
                String suf = m.group(2).toLowerCase(Locale.ROOT);
                return suf.equals("k") ? v * 1_000 : suf.equals("m") ? v * 1_000_000 : v;
            } catch (NumberFormatException ignored) {}
        }
        return -1;
    }

    /** Purse above any menu where something can be bought. */
    private static void drawShopPurse(ItemInfo ii, GuiGraphicsExtractor g, Font font, AbstractContainerScreen<?> scr, int imageWidth, int imageHeight) {
        if (!GuiHelpers.s().shopPurse.get() || scr instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen) return;
        Pattern priceP = compile(GuiHelpers.s().priceLoreRegex.get());
        var pinv = ii.mc.player.getInventory();
        long now = System.currentTimeMillis();
        if (shopScreen != scr || now - shopCheckedAt > 500) {
            shopScreen = scr;
            shopCheckedAt = now;
            shopIs = matches(GuiHelpers.s().shopTitleRegex.get(), scr.getTitle().getString());
            if (!shopIs) for (Slot sl : scr.getMenu().slots) {
                if (sl.container == pinv || !sl.hasItem()) continue;
                if (ii.price(sl.getItem(), priceP) >= 0) { shopIs = true; break; }
            }
        }
        if (!shopIs) return;
        Double purse = com.sacdj.reachthrough.Purse.read(GuiHelpers.s().menuPurseLabel.get(), com.sacdj.reachthrough.Purse.Source.Both);
        String text;
        int color = GuiHelpers.s().menuPurseColor.get().getPacked();
        if (purse == null) text = "Purse: not found (set menu-purse-label)";
        else {
            text = GuiHelpers.s().shopPurseFormat.get().replace("{purse}", money(purse)).replace("{short}", shortMoney(purse));
            Slot h = ((com.sacdj.reachthrough.mixin.AbstractContainerScreenAccessor) scr).reachthrough$hoveredSlot();
            double price = h != null && h.hasItem() && h.container != pinv ? ii.price(h.getItem(), priceP) : -1;
            if (price >= 0) {
                double after = purse - price;
                text += GuiHelpers.s().shopAfterFormat.get().replace("{price}", money(price)).replace("{after}", money(after)).replace("{aftershort}", shortMoney(after));
                if (after < 0) color = 0xFFFF5555;
            }
        }
        int w = font.width(text);
        int x = (imageWidth - w) / 2, y = GuiHelpers.s().menuTotalPos.get() == GuiHelpers.TotalPos.Below ? imageHeight + 4 : com.sacdj.reachthrough.MenuStack.above(font.lineHeight + 2) + 2;
        g.fill(x - 3, y - 2, x + w + 3, y + font.lineHeight, 0xB0000000);
        g.text(font, text, x, y, color, true);
    }

    /** Item Info's reveal-hidden setting: show the names of chance outputs instead of ???. */
    public static boolean revealHiddenOutputs() {
        ItemInfo ii = instance();
        return ii != null && ii.revealHidden.get();
    }

    public static boolean hotbarBackgrounds() {
        ItemInfo m = instance();
        return m != null && m.isActive() && m.inHotbar.get();
    }

    public static boolean hudBackgrounds() {
        ItemInfo m = instance();
        return m != null && m.isActive() && m.inHud.get();
    }

    public static void drawSlotBackground(GuiGraphicsExtractor g, Slot slot) {
        ItemInfo m = instance();
        if (m == null || !slot.hasItem()) return;
        if (m.menuAllowed()) drawBackground(g, slot.getItem(), slot.x, slot.y);
        if (m.isActive()) m.drawFind(g, slot);
    }

    private boolean anyOnlyNew() {
        for (Element e : elements) if (e.onlyNew.get() && e.on()) return true;
        return false;
    }

    /** New enough for only-new marks (always true when no mark uses only-new, so nothing is looked up). */
    private boolean isFresh(ItemStack stack) {
        return !anyOnlyNew() || com.sacdj.reachthrough.NewItems.isNew(stack);
    }

    private boolean rarityOk(Df d) {
        return d == null || (d.rarity >= minRarity.get() && (maxRarity.get() >= 10 || d.rarity <= maxRarity.get()));
    }

    private String titleCacheText, titleCacheRegex;
    private boolean titleCacheResult;

    /** Current menu's title matches name-color-menus (cached per title + regex). */
    private boolean inNameColorMenu() {
        if (!(mc.gui.screen() instanceof AbstractContainerScreen<?> scr)) return false;
        String title = scr.getTitle().getString(), regex = nameColorMenus.get();
        if (!title.equals(titleCacheText) || !regex.equals(titleCacheRegex)) {
            titleCacheText = title;
            titleCacheRegex = regex;
            titleCacheResult = matches(regex, title);
        }
        return titleCacheResult;
    }

    private static void drawFrame(GuiGraphicsExtractor g, int x, int y, int t, int col) {
        g.fill(x - t, y - t, x + 16 + t, y, col);
        g.fill(x - t, y + 16, x + 16 + t, y + 16 + t, col);
        g.fill(x - t, y, x, y + 16, col);
        g.fill(x + 16, y, x + 16 + t, y + 16, col);
    }

    /** Tint + frames behind an item at x, y. */
    public static void drawBackground(GuiGraphicsExtractor g, ItemStack stack, int x, int y) {
        ItemInfo m = instance();
        if (m == null || !m.isActive() || stack == null || stack.isEmpty() || m.hiddenWhileHeld()) return;
        if (com.sacdj.reachthrough.ItemSearch.hides(stack)) return;
        Cached c = m.cached(stack);
        if (!m.rarityOk(c.df)) return;
        m.fresh = m.isFresh(stack);
        if (m.background.shown()) {
            Integer item = null;
            boolean tint = false;
            if (c.df != null && c.df.rarity > 0) {
                item = c.df.color;
                tint = true;
            } else if (c.plainColor != null && (m.bgSource.get() == BgSource.RarityOrNameColor || m.inNameColorMenu())) {
                item = c.plainColor;
                tint = true;
            }
            if (tint) g.fill(x, y, x + 16, y + 16, m.background.argb(item, null));
        }
        int t = m.frameThickness.get();
        if (c.df != null && !c.df.modifiers.isEmpty() && m.frame.shown()) drawFrame(g, x, y, t, m.frame.argb(c.df.color, null));
        else if (c.df != null && m.notInMuseum(stack) && m.museumFrame.shown()) drawFrame(g, x, y, 1, m.museumFrame.argb(c.df.color, null));
    }

    /** rich (may be null) = the same text with colours of its own. */
    private record Mark(Anchor anchor, int line, float scale, String text, int argb, Component rich) {
        Mark(Anchor anchor, int line, float scale, String text, int argb) { this(anchor, line, scale, text, argb, null); }
    }

    /** Marks on the icon (called after the item and its count are drawn). */
    public static void drawBadges(GuiGraphicsExtractor g, Font font, ItemStack stack, int x, int y) {
        ItemInfo m = instance();
        if (m == null || !m.isActive() || stack.isEmpty() || m.hiddenWhileHeld()) return;
        // The Upgrades mark shows in the Museum menu even when the menu filter leaves that menu out.
        boolean onlyUpgrade = drawingMenuSlot && !m.menuAllowed();
        if (onlyUpgrade && m.cached(stack).upgrade == null && m.cached(stack).museum == null) return;
        if (com.sacdj.reachthrough.ItemSearch.hides(stack)) return; // .items search on: only matches keep their marks
        Cached c = m.cached(stack);
        m.fresh = m.isFresh(stack);
        List<Mark> marks = new ArrayList<>(c.rules.size() + 7);
        if (m.custom.shown() && !onlyUpgrade) {
            float cs = m.overrideScale.get() ? m.overrideScaleValue.get().floatValue() : m.customScale.get().floatValue();
            for (Rule r : c.rules) marks.add(new Mark(r.anchor, 0, cs, r.text,
                (m.custom.alpha() << 24) | (r.color != null ? r.color : m.custom.rgb(c.df != null ? c.df.color : c.plainColor, null))));
        }
        Df d = onlyUpgrade ? null : c.df;
        if (m.backpackNumber.shown() && !onlyUpgrade) {
            int n = com.sacdj.reachthrough.Backpacks.number(stack);
            if (n >= 0) marks.add(m.mark(m.backpackNumber, m.backpackNumberFormat.get().replace("{n}", String.valueOf(n)), d != null ? d.color : c.plainColor, null));
        }
        if (c.upgrade != null && m.upgradePoints.shown()) {
            String tot = c.upgrade[1] >= 0 ? String.valueOf(c.upgrade[1]) : "?";
            marks.add(m.mark(m.upgradePoints, m.upgradePointsFormat.get().replace("{n}", String.valueOf(c.upgrade[0])).replace("{total}", tot), c.plainColor, null));
        }
        if (c.museum != null) {
            if (m.museumProgress.shown()) marks.add(m.mark(m.museumProgress, museumText(m.museumProgressFormat.get(), c.museum), c.plainColor, null));
            if (c.museum.hermit() >= 0 && m.hermitMark.shown()) marks.add(m.mark(m.hermitMark, hermitText(m.hermitFormat.get(), c.museum), c.plainColor, null));
        }
        if (d != null && m.rarityOk(d)) {
            if (d.rarity > 0 && m.rarity.shown()) marks.add(m.mark(m.rarity, m.rarityLabelFor(d.rarity), d.color, null));
            GearWorth gw = d.value > 0 || !m.value.shown() ? null : m.gearWorth(stack, d);
            double each = d.value > 0 ? d.value : gw != null ? gw.total() : 0;
            if (each > 0 && m.value.shown()) {
                double v = each * (m.valueOf.get() == ValueOf.Stack ? stack.getCount() : 1);
                if (v >= m.valueMin.get() && (m.valueMax.get() <= 0 || v <= m.valueMax.get())) {
                    String t = (m.valueFormat.get() == ValueFormat.Short ? shortMoney(v) : String.format(Locale.ROOT, "%,d", Math.round(v))) + (m.valueCents.get() ? "¢" : "");
                    marks.add(m.mark(m.value, t, d.color, m.byValue(v)));
                }
            }
            if (!d.outputs.isEmpty() && m.processable.shown()) marks.add(m.mark(m.processable, m.processableSymbol.get(), d.color, null));
            if (!d.enchants.isEmpty() && m.enchant.shown()) {
                Mark mk = m.mark(m.enchant, m.enchantLabel(d), d.color, null);
                if (m.enchantText.get() == EnchantText.SymbolCountAndTotal) mk = new Mark(mk.anchor(), mk.line(), mk.scale(), mk.text(), mk.argb(), m.enchantRich(d));
                marks.add(mk);
            }
            if (!d.modifiers.isEmpty() && m.modifier.shown()) marks.add(m.mark(m.modifier, m.modifierSymbol.get(), d.color, null));
            if (d.artifactNo > 0 && m.artifactNumber.shown()) marks.add(m.mark(m.artifactNumber, m.artifactNumberFormat.get().replace("{n}", String.valueOf(d.artifactNo)), d.color, null));
            if (d.accSlots > 0 && m.accSlots.shown()) marks.add(m.mark(m.accSlots, m.accSlotsFormat.get().replace("{n}", trim(d.accSlots)), d.color, null));
            if (m.notInMuseum(stack) && m.museum.shown()) marks.add(m.mark(m.museum, m.museumSymbol.get(), d.color, null));
            if (!d.category.isEmpty() && m.category.shown()) {
                String sym = m.categorySymbol(d.category);
                if (!sym.isEmpty()) marks.add(m.mark(m.category, sym, d.color, null));
            }
        }
        boolean sh = m.shadow.get();
        boolean bg = m.textBackground.get();
        int bgCol = m.textBackgroundColor.get().getPacked();
        int pad = m.textBackgroundPadding.get();
        for (Mark mk : marks) {
            if (mk.text.isEmpty() || (mk.argb >>> 24) == 0) continue;
            float s = mk.scale;
            int tw = mk.rich != null ? font.width(mk.rich) : font.width(mk.text);
            float w = tw * s, h = (font.lineHeight - 1) * s, step = font.lineHeight * s;
            int col = mk.anchor.ordinal() % 3, row = mk.anchor.ordinal() / 3;
            float bx = col == 0 ? x : col == 1 ? x + (16 - w) / 2 : x + 16 - w;
            float by = row == 0 ? y + mk.line * step : row == 1 ? y + (16 - h) / 2 + mk.line * step : y + 16 - h - mk.line * step;
            g.pose().pushMatrix();
            g.pose().translate(bx, by);
            g.pose().scale(s, s);
            if (bg && (bgCol >>> 24) != 0) g.fill(-pad, -pad, tw + pad - (sh ? 0 : 1), font.lineHeight - 1 + pad, bgCol);
            if (mk.rich != null) g.text(font, mk.rich, 0, 0, mk.argb, sh);
            else g.text(font, mk.text, 0, 0, mk.argb, sh);
            g.pose().popMatrix();
        }
    }

    private String rarityLabelFor(int r) {
        if (rarityText.get() == RarityText.Letter) {
            String[] parts = rarityLetters.get().trim().split("\\s+");
            if (r >= 1 && r <= parts.length && !parts[r - 1].isEmpty()) return parts[r - 1];
        }
        return rarityLabel(r, rarityText.get());
    }

    private Mark mark(Element e, String text, Integer itemColor, Integer byValue) {
        return new Mark(e.anchor.get(), e.line.get(), e.scale(), text, e.argb(itemColor, byValue));
    }

    private int byValue(double v) {
        int lo = valueLowColor.get().getPacked(), mid = valueMidColor.get().getPacked(), hi = valueHighColor.get().getPacked();
        double a = valueLow.get(), b = Math.max(a, valueMid.get()), c = Math.max(b, valueHigh.get());
        if (v <= a) return lo & 0xFFFFFF;
        if (v >= c) return hi & 0xFFFFFF;
        if (v <= b) return lerp(lo, mid, b == a ? 1 : (v - a) / (b - a));
        return lerp(mid, hi, c == b ? 1 : (v - b) / (c - b));
    }

    private String enchantLabel(Df d) {
        return switch (enchantText.get()) {
            case Symbol -> enchantSymbol.get();
            case Short -> {
                StringBuilder sb = new StringBuilder();
                for (String[] e : d.enchants) if (!e[0].isEmpty()) sb.append(Character.toUpperCase(e[0].charAt(0))).append(e[1]);
                yield sb.toString();
            }
            case SymbolAndLevel -> {
                int max = 0;
                for (String[] e : d.enchants) max = Math.max(max, (int) parse(e[1].isEmpty() ? "0" : e[1]));
                yield enchantSymbol.get() + (max > 0 ? max : "");
            }
            case SymbolAndCount -> {
                int n = 0;
                for (String[] e : d.enchants) if (!e[0].isEmpty()) n++;
                yield enchantSymbol.get() + (n > 0 ? n : "");
            }
            case SymbolAndTotal -> enchantSymbol.get() + (enchantTotal(d) > 0 ? enchantTotal(d) : "");
            case SymbolCountAndTotal -> enchantSymbol.get() + enchantCount(d) + "/" + enchantTotal(d);
        };
    }

    private static int enchantCount(Df d) {
        int n = 0;
        for (String[] e : d.enchants) if (!e[0].isEmpty()) n++;
        return n;
    }

    private int enchantTotal(Df d) {
        int sum = 0;
        for (String[] e : d.enchants) sum += (int) parse(e[1].isEmpty() ? "1" : e[1]);
        return sum;
    }

    /** ✦2/8 with the count and the total in their own colours (the symbol and / keep the mark's colour). */
    private Component enchantRich(Df d) {
        MutableComponent c = Component.literal(enchantSymbol.get());
        c.append(Component.literal(String.valueOf(enchantCount(d))).withStyle(Style.EMPTY.withColor(TextColor.fromRgb(enchantCountColor.get().getPacked() & 0xFFFFFF))));
        c.append(Component.literal("/"));
        c.append(Component.literal(String.valueOf(enchantTotal(d))).withStyle(Style.EMPTY.withColor(TextColor.fromRgb(enchantTotalColor.get().getPacked() & 0xFFFFFF))));
        return c;
    }

    private String categorySymbol(String category) {
        String plain = unSmallCaps(category).toLowerCase(Locale.ROOT).trim();
        for (String rule : categorySymbols.get()) {
            int eq = rule.indexOf('=');
            if (eq < 0) continue;
            if (rule.substring(0, eq).trim().toLowerCase(Locale.ROOT).equals(plain)) return rule.substring(eq + 1).trim();
        }
        return "";
    }

    private static final String SMALL = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘꞯʀꜱᴛᴜᴠᴡxʏᴢ";

    private static String unSmallCaps(String s) {
        StringBuilder sb = new StringBuilder();
        for (char ch : s.toCharArray()) {
            int i = SMALL.indexOf(ch);
            sb.append(i >= 0 ? (char) ('a' + i) : ch);
        }
        return sb.toString();
    }

    // ================================================================== Value totals (HUD / tooltip)

    public double valueOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return 0;
        Df d = cached(stack).df;
        if (d == null) return 0;
        if (d.value > 0 || !gearInTotals.get()) return d.value;
        GearWorth w = gearWorth(stack, d);
        return w == null ? 0 : w.total();
    }

    /** Your gear's worth: items that don't sell (tools, armour...) valued through gear-worth; hotbar / armor+offhand / accessory bag optional. */
    public double gearTotal(boolean withHotbar, boolean withArmor, boolean withAccessories) {
        if (mc.player == null || !gearWorth.get()) return 0;
        double sum = 0;
        var pinv = mc.player.getInventory();
        for (int i = 0; i < pinv.getContainerSize(); i++) {
            if (i < 9 && !withHotbar) continue;
            if (i >= 36 && !withArmor) continue;
            sum += gearOf(pinv.getItem(i));
        }
        if (withAccessories) for (ItemStack st : com.sacdj.reachthrough.Backpacks.accessoryItems()) sum += gearOf(st);
        return sum;
    }

    /** One piece of gear: name, worth (-1 = not known yet). */
    public record GearPiece(String name, double worth) {}

    /** Every piece of gear (DF items that don't sell) on you, with what each is worth when that's known. */
    public List<GearPiece> gearPieces(boolean withHotbar, boolean withArmor, boolean withAccessories) {
        List<GearPiece> out = new ArrayList<>();
        if (mc.player == null) return out;
        var pinv = mc.player.getInventory();
        for (int i = 0; i < pinv.getContainerSize(); i++) {
            if (i < 9 && !withHotbar) continue;
            if (i >= 36 && !withArmor) continue;
            addPiece(out, pinv.getItem(i));
        }
        if (withAccessories) for (ItemStack st : com.sacdj.reachthrough.Backpacks.accessoryItems()) addPiece(out, st);
        return out;
    }

    private void addPiece(List<GearPiece> out, ItemStack st) {
        if (st == null || st.isEmpty()) return;
        Df d = cached(st).df;
        if (d == null || d.value > 0 || com.sacdj.reachthrough.Backpacks.isBackpack(st)) return;
        GearWorth w = gearWorth.get() ? gearWorth(st, d) : null;
        out.add(new GearPiece(st.getHoverName().getString().replaceAll("\\p{Cf}", "").trim(), w == null ? -1 : w.total() * st.getCount()));
    }

    private double gearOf(ItemStack st) {
        if (st == null || st.isEmpty()) return 0;
        Df d = cached(st).df;
        if (d == null) return 0;
        GearWorth w = gearWorth(st, d);
        return w == null ? 0 : w.total() * st.getCount();
    }

    /** recipe = through the recipe; extras = enchants + modifiers; missing = ingredients with no known value. */
    private record GearWorth(double total, double recipe, double extras, List<String> missing) {}

    /** Worth of an item that doesn't sell (only when gear-worth is on and there's something to count), else null. */
    private GearWorth gearWorth(ItemStack stack, Df d) {
        if (!gearWorth.get() || d.value > 0) return null;
        var crafted = com.sacdj.reachthrough.ItemWorth.crafted(stack.getHoverName().getString());
        double recipe = crafted == null ? 0 : crafted.total();
        List<String> missing = new ArrayList<>(crafted == null ? List.of() : crafted.missing());
        double extras = com.sacdj.reachthrough.ItemWorth.enchants(d.enchants, enchantValues.get())
            + com.sacdj.reachthrough.ItemWorth.modifiers(d.modifiers, modifierValues.get());
        if (learnedEnchantWorth.get()) extras += com.sacdj.reachthrough.ItemWorth.learnedEnchants(d.enchants, enchantValues.get(), missing);
        if (enhanceWorth.get()) extras += com.sacdj.reachthrough.ItemWorth.enhancements(com.sacdj.reachthrough.Enhancements.tier(stack), enhanceItems.get(), missing);
        if (recipe + extras <= 0) return null;
        return new GearWorth(recipe + extras, recipe, extras, missing);
    }

    /** {inventory total, open-menu total (or -1 with no menu), held stack}. */
    public double[] totals() { return totals(true, true); }

    /** {inventory total, open-menu total (or -1 with no menu), held stack}; hotbar / armor+offhand optional. */
    public double[] totals(boolean withHotbar, boolean withArmor) {
        if (mc.player == null) return new double[] {0, -1, 0};
        double inv = 0, menu = -1;
        var pinv = mc.player.getInventory();
        for (int i = 0; i < pinv.getContainerSize(); i++) {
            if (i < 9 && !withHotbar) continue;
            if (i >= 36 && !withArmor) continue; // 36-39 armor, 40 offhand
            ItemStack st = pinv.getItem(i);
            inv += valueOf(st) * st.getCount();
        }
        ItemStack h = mc.player.getMainHandItem();
        double held = valueOf(h) * h.getCount();
        if (mc.gui.screen() instanceof AbstractContainerScreen<?> scr && !(scr instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen)) {
            menu = 0;
            for (Slot sl : scr.getMenu().slots) {
                if (sl.container == pinv || !sl.hasItem()) continue;
                menu += valueOf(sl.getItem()) * sl.getItem().getCount();
            }
        }
        return new double[] {inv, menu, held};
    }

    // ================================================================== Parsing (cached per stack)

    private record Rule(Anchor anchor, String text, Integer color) {}

    private static final class Cached {
        Object name, lore;
        int count;
        Integer plainColor;
        List<Rule> rules = List.of();
        Df df;
        int[] upgrade;
        /** The Museum Progression item's numbers, null on any other item. */
        com.sacdj.reachthrough.MuseumProgress.Progress museum;
    }

    /** What DiamondFire's hypercube:* tags say about an item. */
    private static final class Df {
        int rarity;
        Integer color;
        String id = "", category = "";
        double value, time, accSlots;
        boolean artifact;
        int artifactNo;
        final List<String[]> outputs = new ArrayList<>();
        final List<String[]> enchants = new ArrayList<>();
        final List<String> modifiers = new ArrayList<>(), stats = new ArrayList<>();
    }

    private Cached cached(ItemStack stack) {
        Component name = stack.getHoverName();
        ItemLore lore = stack.get(DataComponents.LORE);
        Cached c = cache.get(stack);
        if (c != null && c.name == name && c.lore == lore && c.count == stack.getCount()) return c;
        c = new Cached();
        c.name = name;
        c.lore = lore;
        c.count = stack.getCount();
        c.plainColor = firstColor(name);
        if (c.plainColor != null && ignoreWhite.get()) {
            int rgb = c.plainColor;
            int r = (rgb >> 16) & 255, gr = (rgb >> 8) & 255, b = rgb & 255;
            if (Math.abs(r - gr) < 12 && Math.abs(gr - b) < 12) c.plainColor = null; // white / grey / black
        }
        c.df = parseDf(stack, name, lore);
        c.rules = rules(name, lore);
        c.upgrade = upgradePoints(stack, lore);
        if (stack.getHoverName().getString().trim().equalsIgnoreCase("Museum Progression")) c.museum = com.sacdj.reachthrough.MuseumProgress.parse(stack);
        cache.put(stack, c);
        return c;
    }

    private Df parseDf(ItemStack stack, Component name, ItemLore lore) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null || data.isEmpty()) return null;
        CompoundTag pbv = data.copyTag().getCompoundOrEmpty("PublicBukkitValues");
        if (!pbv.contains("hypercube:rarity") && !pbv.contains("hypercube:id")) return null;
        Df d = new Df();
        d.id = pbv.getStringOr("hypercube:id", "");
        d.rarity = (int) Math.round(pbv.getDoubleOr("hypercube:rarity", 0));
        d.color = firstColor(name);
        d.category = pbv.getStringOr("hypercube:category", "");
        d.value = pbv.getDoubleOr("hypercube:value", 0);
        com.sacdj.reachthrough.ItemLooks.learn(d.id, stack);
        if (d.value > 0) com.sacdj.reachthrough.ItemWorth.learn(name.getString(), d.value);
        d.time = pbv.getDoubleOr("hypercube:time", 0);
        d.accSlots = pbv.getDoubleOr("hypercube:acc-slots", 0);
        d.artifact = pbv.contains("hypercube:artifact");
        d.artifactNo = (int) Math.round(pbv.getDoubleOr("hypercube:artifact", 0));
        for (String part : pbv.getStringOr("hypercube:processing", "").split(",")) {
            String[] o = part.split(":");
            if (o.length >= 3 && !o[0].isBlank()) d.outputs.add(new String[] {o[0].trim(), o[1].trim(), o[2].trim()});
            else if (o.length == 1 && !o[0].isBlank()) d.outputs.add(new String[] {o[0].trim(), "1", "1"});
        }
        for (String e : pbv.getStringOr("hypercube:enchants", "").split(",")) {
            if (e.isBlank()) continue;
            String[] kv = e.split(":");
            d.enchants.add(new String[] {kv[0].trim(), kv.length > 1 ? kv[1].trim() : ""});
        }
        Set<String> known = Set.of("rarity", "id", "category", "value", "lore", "time", "processing", "enchants", "acc-slots");
        for (String key : pbv.keySet()) {
            if (!key.startsWith("hypercube:")) continue;
            String k = key.substring(10);
            if (known.contains(k)) continue;
            var t = pbv.get(key);
            String v = t == null ? "" : t.asString().orElse(t.toString());
            if (v.endsWith(".0")) v = v.substring(0, v.length() - 2);
            boolean mod = false;
            for (String mk : modifierKeys.get()) if (!mk.isBlank() && k.toLowerCase(Locale.ROOT).contains(mk.trim().toLowerCase(Locale.ROOT))) mod = true;
            if (mod) d.modifiers.add(pretty(k) + (v.isEmpty() ? "" : ": " + v));
            else d.stats.add(pretty(k) + ": " + v);
        }
        if (lore != null && !modifierLore.get().isBlank()) {
            Pattern p = compile(modifierLore.get());
            if (p != null) for (Component l : lore.lines()) {
                String t = l.getString();
                if (p.matcher(t).find()) d.modifiers.add(t.trim());
            }
        }
        return d;
    }

    private List<Rule> rules(Component name, ItemLore lore) {
        if (badgeRules.get().isEmpty()) return List.of();
        List<String> texts = new ArrayList<>();
        texts.add(name.getString());
        if (lore != null) for (Component l : lore.lines()) texts.add(l.getString());
        List<Rule> out = new ArrayList<>();
        Set<Anchor> used = new HashSet<>();
        for (String rule : badgeRules.get()) {
            String[] p = rule.split(";");
            if (p.length < 2) continue;
            Anchor anchor = parseAnchor(p.length > 2 ? p[2].trim() : "TL");
            if (used.contains(anchor)) continue;
            Pattern pat = compile(p[0].trim());
            if (pat == null) continue;
            String colorText = p.length > 3 ? p[3].trim() : "";
            Integer color = colorText.isEmpty() || colorText.equalsIgnoreCase("item") ? null : parseColor(colorText);
            for (String t : texts) {
                Matcher mt = pat.matcher(t);
                if (!mt.find()) continue;
                String text = p[1].trim();
                for (int gi = mt.groupCount(); gi >= 1; gi--) text = text.replace("$" + gi, mt.group(gi) == null ? "" : mt.group(gi));
                out.add(new Rule(anchor, text, color));
                used.add(anchor);
                break;
            }
        }
        return out;
    }

    private static final Map<String, Anchor> SHORT_ANCHORS = new HashMap<>(Map.of(
        "TL", Anchor.TopLeft, "TC", Anchor.TopCenter, "TR", Anchor.TopRight, "ML", Anchor.MiddleLeft, "C", Anchor.Center,
        "MR", Anchor.MiddleRight, "BL", Anchor.BottomLeft, "BC", Anchor.BottomCenter, "BR", Anchor.BottomRight));

    private static Anchor parseAnchor(String s) {
        Anchor a = SHORT_ANCHORS.get(s.toUpperCase(Locale.ROOT));
        if (a != null) return a;
        for (Anchor x : Anchor.values()) if (x.name().equalsIgnoreCase(s)) return x;
        return Anchor.TopLeft;
    }

    private static Integer firstColor(Component text) {
        Integer[] out = {null};
        text.visit((Style style, String part) -> {
            if (!part.isBlank() && style.getColor() != null) {
                out[0] = style.getColor().getValue();
                return Optional.of(Boolean.TRUE);
            }
            return Optional.empty();
        }, Style.EMPTY);
        return out[0];
    }

    // ================================================================== Formatting

    private static final String[] RARITY = {"", "Mundane", "Common", "Uncommon", "Rare", "Epic", "Legendary", "Mythic", "Divine", "Special", "", "", "", "Artifact"};

    private static String rarityName(int r) { return r >= 0 && r < RARITY.length && !RARITY[r].isEmpty() ? RARITY[r] : "Rarity " + r; }

    private static String rarityLabel(int r, RarityText mode) {
        String n = rarityName(r);
        return switch (mode) {
            case Letter -> n.substring(0, 1);
            case Number -> String.valueOf(r);
            case Short -> n.length() > 3 ? n.substring(0, 3) : n;
            case Name -> n;
        };
    }

    public static String money(double v) { return String.format(Locale.ROOT, "%,d¢", Math.round(v)); }

    public static String shortMoney(double v) {
        if (v >= 1_000_000) return String.format(Locale.ROOT, v >= 10_000_000 ? "%.0fM" : "%.1fM", v / 1_000_000);
        if (v >= 1_000) return String.format(Locale.ROOT, v >= 10_000 ? "%.0fk" : "%.1fk", v / 1_000);
        return String.valueOf(Math.round(v));
    }

    private static String trim(double v) { return v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.1f", v); }

    private static String pct(double p) {
        return (p >= 10 ? String.format(Locale.ROOT, "%.0f", p) : p >= 1 ? String.format(Locale.ROOT, "%.1f", p) : String.format(Locale.ROOT, "%.2f", p)) + "%";
    }

    private static double parse(String s) {
        try {
            return Double.parseDouble(s.trim());
        } catch (Exception e) {
            return 1;
        }
    }

    private static String clock(double secs) {
        long t = Math.round(secs);
        return t >= 3600 ? String.format("%d:%02d:%02d", t / 3600, t / 60 % 60, t % 60) : String.format("%d:%02d", t / 60, t % 60);
    }

    private static String pretty(String id) {
        StringBuilder sb = new StringBuilder();
        for (String w : id.trim().split("_")) if (!w.isEmpty()) sb.append(sb.length() > 0 ? " " : "").append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        return sb.toString();
    }

    private static String roman(String n) {
        return switch (n) {
            case "1" -> "I"; case "2" -> "II"; case "3" -> "III"; case "4" -> "IV"; case "5" -> "V";
            case "6" -> "VI"; case "7" -> "VII"; case "8" -> "VIII"; case "9" -> "IX"; case "10" -> "X";
            default -> n;
        };
    }

    private static final Map<String, Integer> NAMED = Map.ofEntries(
        Map.entry("black", 0x000000), Map.entry("dark_blue", 0x0000AA), Map.entry("dark_green", 0x00AA00), Map.entry("dark_aqua", 0x00AAAA),
        Map.entry("dark_red", 0xAA0000), Map.entry("dark_purple", 0xAA00AA), Map.entry("gold", 0xFFAA00), Map.entry("gray", 0xAAAAAA),
        Map.entry("dark_gray", 0x555555), Map.entry("dark_grey", 0x555555), Map.entry("grey", 0xAAAAAA), Map.entry("blue", 0x5555FF), Map.entry("green", 0x55FF55), Map.entry("aqua", 0x55FFFF),
        Map.entry("red", 0xFF5555), Map.entry("light_purple", 0xFF55FF), Map.entry("pink", 0xFF55FF), Map.entry("yellow", 0xFFFF55),
        Map.entry("white", 0xFFFFFF), Map.entry("orange", 0xFF8800), Map.entry("lime", 0x55FF55)
    );

    private static int parseColor(String s) {
        Integer named = NAMED.get(s.toLowerCase(Locale.ROOT));
        if (named != null) return named;
        TextColor tc = TextColor.parseColor(s.startsWith("#") ? s : "#" + s).result().orElse(null);
        return tc != null ? tc.getValue() : 0xFFFFFF;
    }
}
