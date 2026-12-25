package com.sacdj.reachthrough.hud;

import com.sacdj.reachthrough.modules.ItemInfo;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.ColorSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.hud.HudElement;
import meteordevelopment.meteorclient.systems.hud.HudElementInfo;
import meteordevelopment.meteorclient.systems.hud.HudRenderer;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;

import java.util.ArrayList;
import java.util.List;

/** item-value: what your inventory (and the held stack / open menu) is worth, from DF item data, plus your purse and a total. */
public class ValueHud extends HudElement {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgLook = settings.createGroup("Look");

    private final Setting<Boolean> hotbar = sgGeneral.add(new BoolSetting.Builder()
        .name("include-hotbar")
        .description("Count your hotbar in the inventory total.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> armor = sgGeneral.add(new BoolSetting.Builder()
        .name("include-armor-and-offhand")
        .description("Count worn armor and the offhand item in the inventory total.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> showInventory = sgGeneral.add(new BoolSetting.Builder()
        .name("show-inventory")
        .description("A line with what your inventory is worth. (The Total can still count it when this is off.)")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> held = sgGeneral.add(new BoolSetting.Builder()
        .name("show-held")
        .description("A line for the stack in your hand.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> menu = sgGeneral.add(new BoolSetting.Builder()
        .name("show-menu")
        .description("A line for the open chest/menu (not counting your own inventory).")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> showGear = sgGeneral.add(new BoolSetting.Builder()
        .name("show-gear")
        .description("A Gear line: what your tools, armour and other gear that doesn't sell are worth (Item Info's gear-worth: recipe, enchants, tier upgrades).")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> gearAccessories = sgGeneral.add(new BoolSetting.Builder()
        .name("gear-includes-accessories")
        .description("Count the accessory bag (as last opened) in the Gear line.")
        .defaultValue(true)
        .visible(showGear::get)
        .build());

    private final Setting<Boolean> gearHotbar = sgGeneral.add(new BoolSetting.Builder()
        .name("gear-includes-hotbar")
        .description("Count your hotbar (pickaxe, tools...) in the Gear line, whatever include-hotbar says for the inventory total.")
        .defaultValue(true)
        .visible(showGear::get)
        .build());

    private final Setting<Boolean> gearArmor = sgGeneral.add(new BoolSetting.Builder()
        .name("gear-includes-armor")
        .description("Count worn armour and the offhand item in the Gear line, whatever include-armor-and-offhand says for the inventory total.")
        .defaultValue(true)
        .visible(showGear::get)
        .build());

    private final Setting<Boolean> gearBreakdown = sgGeneral.add(new BoolSetting.Builder()
        .name("gear-breakdown")
        .description("Under the Gear line, one line per piece of gear with what it's worth (? = worth not known yet: open its recipe so it can be learned).")
        .defaultValue(false)
        .visible(showGear::get)
        .build());

    public enum Format { Short, Full }

    private final Setting<Format> format = sgGeneral.add(new meteordevelopment.meteorclient.settings.EnumSetting.Builder<Format>()
        .name("number-format")
        .description("Short = 15k\u00A2 / 1.2M\u00A2, Full = 15,000\u00A2.")
        .defaultValue(Format.Full)
        .build());

    private String fmt(double v) {
        return format.get() == Format.Short ? ItemInfo.shortMoney(v) + "\u00A2" : ItemInfo.money(v);
    }

    // ---------------------------------------------------------------- total + purse

    private final SettingGroup sgTotal = settings.createGroup("Total Money");

    public enum TotalMode { Both, InventoryOnly, PurseOnly }
    public enum PurseSource { Both, Scoreboard, TabList }

    private final Setting<Boolean> showTotal = sgTotal.add(new BoolSetting.Builder()
        .name("show-total")
        .description("A Total line at the top.")
        .defaultValue(true)
        .build());

    private final Setting<TotalMode> totalMode = sgTotal.add(new meteordevelopment.meteorclient.settings.EnumSetting.Builder<TotalMode>()
        .name("total-counts")
        .description("Both = purse + what your inventory is worth. InventoryOnly = just the inventory's worth. PurseOnly = just your purse.")
        .defaultValue(TotalMode.Both)
        .visible(showTotal::get)
        .build());

    private final Setting<Boolean> showPurse = sgTotal.add(new BoolSetting.Builder()
        .name("show-purse")
        .description("A Purse line with the money you have.")
        .defaultValue(true)
        .build());

    private final Setting<PurseSource> purseSource = sgTotal.add(new meteordevelopment.meteorclient.settings.EnumSetting.Builder<PurseSource>()
        .name("purse-source")
        .description("Where your purse is read from: the scoreboard sidebar, the tab list (header, footer, player list), or both (sidebar first).")
        .defaultValue(PurseSource.Both)
        .build());

    private final Setting<String> purseLabel = sgTotal.add(new meteordevelopment.meteorclient.settings.StringSetting.Builder()
        .name("purse-label")
        .description("Text in front of your money on that line, e.g. \"Purse\" or \"Money\" (case doesn't matter). Empty = automatic: the first line with a \u00A2 amount.")
        .defaultValue("")
        .build());

    /** Your purse from the sidebar / tab list, or null if it can't be found. */
    private Double purse() {
        return com.sacdj.reachthrough.Purse.read(purseLabel.get(), com.sacdj.reachthrough.Purse.Source.valueOf(purseSource.get().name()));
    }

    private final Setting<Boolean> hideZero = sgGeneral.add(new BoolSetting.Builder()
        .name("hide-when-zero")
        .description("Show nothing while everything is worth 0 (e.g. not on the DF plot).")
        .defaultValue(false)
        .build());

    private final Setting<SettingColor> totalColor = sgLook.add(new ColorSetting.Builder()
        .name("total-color")
        .defaultValue(new SettingColor(255, 215, 70))
        .build());

    private final Setting<SettingColor> otherColor = sgLook.add(new ColorSetting.Builder()
        .name("other-color")
        .defaultValue(new SettingColor(220, 220, 220))
        .build());

    private final Setting<Boolean> shadow = sgLook.add(new BoolSetting.Builder()
        .name("shadow")
        .defaultValue(true)
        .build());

    private final Setting<Double> scale = sgLook.add(new DoubleSetting.Builder()
        .name("scale")
        .defaultValue(1)
        .range(0.5, 3)
        .sliderRange(0.5, 2)
        .build());

    public ValueHud(HudElementInfo<?> info) {
        super(info);
    }

    private final Setting<meteordevelopment.meteorclient.systems.hud.Alignment> alignment = Rows.alignmentSetting(sgLook);

    @Override
    public void render(HudRenderer renderer) {
        ItemInfo ii = Modules.get() == null ? null : Modules.get().get(ItemInfo.class);
        double[] t = ii == null ? new double[] {0, -1, 0} : ii.totals(hotbar.get(), armor.get());
        List<String> lines = new ArrayList<>();
        List<SettingColor> colors = new ArrayList<>();
        Double purse = (showPurse.get() || (showTotal.get() && totalMode.get() != TotalMode.InventoryOnly)) ? purse() : null;
        if (showTotal.get()) {
            double total = switch (totalMode.get()) {
                case Both -> t[0] + (purse != null ? purse : 0);
                case InventoryOnly -> t[0];
                case PurseOnly -> purse != null ? purse : 0;
            };
            boolean noPurse = purse == null && totalMode.get() != TotalMode.InventoryOnly;
            lines.add("Total: " + fmt(total) + (noPurse ? " (purse not found)" : ""));
            colors.add(totalColor.get());
        }
        if (showPurse.get()) {
            lines.add("Purse: " + (purse != null ? fmt(purse) : "not found"));
            colors.add(showTotal.get() ? otherColor.get() : totalColor.get());
        }
        if (showInventory.get()) {
            lines.add("Inventory: " + fmt(t[0]));
            colors.add(showTotal.get() || showPurse.get() ? otherColor.get() : totalColor.get());
        }
        if (showGear.get() && ii != null) {
            var pieces = ii.gearPieces(gearHotbar.get(), gearArmor.get(), gearAccessories.get());
            double sum = 0;
            int unknown = 0;
            for (var p : pieces) { if (p.worth() >= 0) sum += p.worth(); else unknown++; }
            lines.add("Gear: " + fmt(sum) + (unknown > 0 ? " (" + unknown + " unknown)" : ""));
            colors.add(otherColor.get());
            if (gearBreakdown.get()) for (var p : pieces) {
                lines.add("  " + p.name() + ": " + (p.worth() >= 0 ? fmt(p.worth()) : "?"));
                colors.add(otherColor.get());
            }
        }
        if (held.get() && t[2] > 0) { lines.add("Held: " + fmt(t[2])); colors.add(otherColor.get()); }
        if (menu.get() && t[1] >= 0) { lines.add("Menu: " + fmt(t[1])); colors.add(otherColor.get()); }
        if (hideZero.get() && t[0] <= 0 && t[2] <= 0 && t[1] <= 0 && (purse == null || purse <= 0) && !isInEditor()) {
            setSize(0, 0);
            return;
        }
        if (lines.isEmpty()) {
            if (isInEditor()) { lines.add("Money HUD (nothing shown)"); colors.add(otherColor.get()); }
            else { setSize(0, 0); return; }
        }
        Rows rows = new Rows();
        for (int i = 0; i < lines.size(); i++) rows.text(lines.get(i), colors.get(i));
        rows.draw(this, renderer, shadow.get(), scale.get(), alignment.get());
    }
}
