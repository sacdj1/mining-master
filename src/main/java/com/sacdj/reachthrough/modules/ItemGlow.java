package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.ReachThroughAddon;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.ColorSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;

/**
 * Item Glow: items lying on the floor get the vanilla glowing outline (seen through walls), coloured by the item's
 * name colour, its rarity's colour, a colour you pick per rarity, or one colour for everything.
 * Hooks: Minecraft.shouldEntityAppearGlowing and Entity.getTeamColor (ItemGlowMixin).
 */
@Works(Works.Where.MiningMasters)
public class ItemGlow extends Module {
    public enum ColorSource { NameColor, RarityColor, CustomRarityColor, Single }

    private static final String[] RARITY = {"", "Mundane", "Common", "Uncommon", "Rare", "Epic", "Legendary", "Mythic", "Divine", "Special"};
    /** Starting rarity colours (replaced by what DF items are actually seen with, for RarityColor). */
    private static final int[] DEFAULT_RARITY = {0xFFFFFF, 0xAAAAAA, 0xFFFFFF, 0x55FF55, 0x5555FF, 0xAA00AA, 0xFFAA00, 0xFF55FF, 0x55FFFF, 0xFF5555};

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgCustom = settings.createGroup("Custom Rarity Colours");

    private final Setting<ColorSource> source = sgGeneral.add(new EnumSetting.Builder<ColorSource>()
        .name("color-source")
        .description("NameColor: the colour of the item's name. RarityColor: the usual colour of its rarity (learned from DF items). "
            + "CustomRarityColor: your colour per rarity (below). Single: one colour for every item.")
        .defaultValue(ColorSource.NameColor)
        .build());

    private final Setting<SettingColor> single = sgGeneral.add(new ColorSetting.Builder()
        .name("single-color")
        .defaultValue(new SettingColor(255, 255, 255))
        .visible(() -> source.get() == ColorSource.Single)
        .build());

    private final Setting<Integer> minRarity = sgGeneral.add(new IntSetting.Builder()
        .name("min-rarity")
        .description("Only items of this rarity or higher glow (1 Mundane ... 9 Special). 0 = every item, also ones without a rarity.")
        .defaultValue(0)
        .range(0, 9)
        .sliderRange(0, 9)
        .build());

    private final Setting<Boolean> plainItems = sgGeneral.add(new BoolSetting.Builder()
        .name("glow-uncoloured-items")
        .description("Items with no colour to use (plain name, no rarity) glow in the fallback colour. Off: they don't glow.")
        .defaultValue(true)
        .visible(() -> source.get() != ColorSource.Single)
        .build());

    private final Setting<SettingColor> fallback = sgGeneral.add(new ColorSetting.Builder()
        .name("fallback-color")
        .defaultValue(new SettingColor(255, 255, 255))
        .visible(() -> source.get() != ColorSource.Single && plainItems.get())
        .build());

    private final Setting<Boolean> noEsp = sgGeneral.add(new BoolSetting.Builder()
        .name("no-esp")
        .description("Only items you can actually see glow: none through walls or blocks (checked with a line of sight from your eyes).")
        .defaultValue(true)
        .visible(() -> !com.sacdj.reachthrough.NoEsp.forced())
        .build());

    private final Setting<Integer> range = sgGeneral.add(new IntSetting.Builder()
        .name("range")
        .description("Only items within this many blocks glow. 0 = any distance.")
        .defaultValue(64)
        .range(0, 512)
        .sliderRange(0, 256)
        .build());

    @SuppressWarnings("unchecked")
    private final Setting<SettingColor>[] custom = new Setting[RARITY.length];

    { // one colour per rarity (index 0 = items without a rarity)
        for (int r = 0; r < RARITY.length; r++) {
            int rgb = DEFAULT_RARITY[r];
            custom[r] = sgCustom.add(new ColorSetting.Builder()
                .name(r == 0 ? "no-rarity" : RARITY[r].toLowerCase())
                .description(r == 0 ? "Items without a rarity." : RARITY[r] + " (rarity " + r + ") items.")
                .defaultValue(new SettingColor((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255))
                .visible(() -> source.get() == ColorSource.CustomRarityColor)
                .build());
        }
    }

    /** rarity -> name colour last seen on a DF item of that rarity. */
    private static final Map<Integer, Integer> learned = new HashMap<>();
    /** Per stack (identity): {rarity, name colour or -1}. */
    private final Map<ItemStack, int[]> cache = new WeakHashMap<>();

    /** entity id -> {checked at (ms), visible 1/0}: line-of-sight results, refreshed every 100 ms. */
    private final Map<Integer, long[]> sight = new HashMap<>();

    /** A clear line from your eyes to the item (its middle or its top). */
    private boolean visible(ItemEntity e) {
        long now = System.currentTimeMillis();
        long[] c = sight.get(e.getId());
        if (c != null && now - c[0] < 100) return c[1] == 1;
        if (sight.size() > 512) sight.clear();
        net.minecraft.world.phys.Vec3 eye = mc.player.getEyePosition();
        var box = e.getBoundingBox();
        boolean seen = false;
        for (double y : new double[] {(box.minY + box.maxY) / 2, box.maxY - 0.01}) {
            net.minecraft.world.phys.Vec3 to = new net.minecraft.world.phys.Vec3(e.getX(), y, e.getZ());
            var hit = mc.level.clip(new net.minecraft.world.level.ClipContext(eye, to, net.minecraft.world.level.ClipContext.Block.VISUAL,
                net.minecraft.world.level.ClipContext.Fluid.NONE, mc.player));
            if (hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS) { seen = true; break; }
        }
        sight.put(e.getId(), new long[] {now, seen ? 1 : 0});
        return seen;
    }

    public ItemGlow() {
        super(ReachThroughAddon.CATEGORY, "item-glow", "Items on the floor glow (seen through walls) in their name, rarity or your own colour.");
    }

    @Override
    public void onDeactivate() {
        cache.clear();
        sight.clear();
    }

    private static ItemGlow active() {
        Modules m = Modules.get();
        ItemGlow g = m == null ? null : m.get(ItemGlow.class);
        return g != null && g.isActive() ? g : null;
    }

    /** {rarity, name colour (-1 = none / plain)} for a stack, cached. */
    private int[] info(ItemStack st) {
        int[] c = cache.get(st);
        if (c != null) return c;
        int rarity = 0;
        CustomData data = st.get(DataComponents.CUSTOM_DATA);
        if (data != null && !data.isEmpty()) {
            CompoundTag pbv = data.copyTag().getCompoundOrEmpty("PublicBukkitValues");
            rarity = (int) Math.round(pbv.getDoubleOr("hypercube:rarity", 0));
        }
        Integer col = firstColor(st.getHoverName());
        if (col != null) {
            int r = (col >> 16) & 255, g = (col >> 8) & 255, b = col & 255;
            if (Math.abs(r - g) < 12 && Math.abs(g - b) < 12 && rarity == 0) col = null; // plain white / grey name
        }
        if (rarity > 0 && col != null) learned.put(rarity, col);
        c = new int[] {rarity, col == null ? -1 : col};
        cache.put(st, c);
        return c;
    }

    /** The outline colour for this item entity, or null = it doesn't glow (from us). */
    private Integer color(ItemEntity e) {
        if (range.get() > 0 && mc.player != null && e.distanceToSqr(mc.player) > (double) range.get() * range.get()) return null;
        ItemStack st = e.getItem();
        if (st.isEmpty()) return null;
        if ((noEsp.get() || com.sacdj.reachthrough.NoEsp.forced()) && (mc.player == null || mc.level == null || !visible(e))) return null;
        int[] i = info(st);
        int rarity = i[0];
        if (rarity < minRarity.get()) return null;
        Integer out = switch (source.get()) {
            case Single -> single.get().getPacked() & 0xFFFFFF;
            case NameColor -> i[1] >= 0 ? i[1] : null;
            case RarityColor -> rarity > 0 ? learned.getOrDefault(rarity, DEFAULT_RARITY[Math.min(rarity, DEFAULT_RARITY.length - 1)]) : (i[1] >= 0 ? i[1] : null);
            case CustomRarityColor -> rarity < custom.length ? custom[rarity].get().getPacked() & 0xFFFFFF : null;
        };
        if (out == null && plainItems.get()) out = fallback.get().getPacked() & 0xFFFFFF;
        return out;
    }

    // ---- from ItemGlowMixin

    public static boolean glows(Entity e) {
        ItemGlow g = active();
        return g != null && e instanceof ItemEntity ie && g.color(ie) != null;
    }

    /** Outline colour for a glowing item entity, or null to leave the vanilla team colour. */
    public static Integer outline(Entity e) {
        ItemGlow g = active();
        return g != null && e instanceof ItemEntity ie ? g.color(ie) : null;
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
}
