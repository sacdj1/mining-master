package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.ReachThroughAddon;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.KeybindSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * Debug: writes a snapshot of every item in the open inventory/container (or just the hovered/held one) to a
 * text file: slot, id, count, name, lore, and the item's complete data (every component, as SNBT).
 * Files go to .minecraft/mining-master/snapshots/. Also available as .snapshot [hovered].
 */
@Works(Works.Where.Anywhere)
public class InventorySnapshot extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Keybind> snapKey = sgGeneral.add(new KeybindSetting.Builder()
        .name("snapshot-key")
        .description("Snapshot every item in the open screen (or your own inventory, armour and offhand when no screen is open). Works with a menu open.")
        .defaultValue(Keybind.none())
        .action(() -> snapshotAll())
        .build()
    );

    private final Setting<Keybind> hoveredKey = sgGeneral.add(new KeybindSetting.Builder()
        .name("hovered-item-key")
        .description("Snapshot only the item under your mouse (or in your hand when no screen is open).")
        .defaultValue(Keybind.none())
        .action(() -> snapshotHovered())
        .build()
    );

    private final Setting<Boolean> includePlayer = sgGeneral.add(new BoolSetting.Builder()
        .name("include-your-inventory")
        .description("With a chest/menu open, also include your own inventory slots in the snapshot.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> includeEmpty = sgGeneral.add(new BoolSetting.Builder()
        .name("include-empty-slots")
        .description("List empty slots too (useful to see the layout of a server menu).")
        .defaultValue(false)
        .build()
    );

    public InventorySnapshot() {
        super(ReachThroughAddon.DEV_CATEGORY, "inventory-snapshot", "Debug: saves every item in an inventory with all its data (name, lore, every component) to a file.");
        runInMainMenu = true;
    }

    // Keys work whether or not the module is toggled on; the module only holds the settings.

    public void snapshotAll() {
        if (mc.player == null || mc.level == null) {
            error("Not in a world.");
            return;
        }
        List<String[]> entries = new ArrayList<>(); // {slot label, stack data}
        String where;
        if (mc.gui.screen() instanceof AbstractContainerScreen<?> screen) {
            where = screen.getTitle().getString() + " (" + screen.getClass().getSimpleName() + ")\n" + container(screen);
            for (Slot slot : screen.getMenu().slots) {
                boolean mine = slot.container == mc.player.getInventory();
                if (mine && !includePlayer.get() && !(screen instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen)) continue;
                if (!slot.hasItem() && !includeEmpty.get()) continue;
                entries.add(new String[] {"slot " + slot.index + (mine ? " (your inventory " + slot.getContainerSlot() + ")" : ""), describe(slot.getItem())});
            }
        } else {
            where = "Own inventory";
            var inv = mc.player.getInventory();
            for (int i = 0; i < inv.getContainerSize(); i++) {
                ItemStack st = inv.getItem(i);
                if (st.isEmpty() && !includeEmpty.get()) continue;
                entries.add(new String[] {"inventory " + i + (i < 9 ? " (hotbar)" : ""), describe(st)});
            }
        }
        if (entries.isEmpty() && !(mc.gui.screen() instanceof AbstractContainerScreen<?>)) {
            error("No items to snapshot.");
            return;
        }
        write(where, entries, mc.gui.screen() instanceof AbstractContainerScreen<?> sc
            ? sc.getTitle().getString().replaceAll("\\p{Cf}", "").strip() : "inventory");
    }

    public void snapshotHovered() {
        if (mc.player == null || mc.level == null) {
            error("Not in a world.");
            return;
        }
        ItemStack stack = ItemStack.EMPTY;
        String label = "held item";
        if (mc.gui.screen() instanceof AbstractContainerScreen<?> screen) {
            Slot s = ((com.sacdj.reachthrough.mixin.AbstractContainerScreenAccessor) screen).reachthrough$hoveredSlot();
            if (s != null && s.hasItem()) {
                stack = s.getItem();
                label = "slot " + s.index;
            }
        }
        if (stack.isEmpty()) stack = mc.player.getMainHandItem();
        if (stack.isEmpty()) stack = mc.player.getOffhandItem();
        if (stack.isEmpty()) {
            error("Not hovering or holding an item.");
            return;
        }
        List<String[]> one = new ArrayList<>();
        one.add(new String[] {label, describe(stack)});
        write("Single item", one, BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath());
    }

    // ---- the open container: name (raw, invisible characters shown, styled), menu type, size, what you hold

    private record Seen(long at, String what) {}
    private static final java.util.ArrayDeque<Seen> history = new java.util.ArrayDeque<>();
    private static Object lastScreen;

    /** Every tick (ActivationWatchdog): remember the last screens opened / closed, for the snapshot. */
    public static void trackScreens() {
        var mc = net.minecraft.client.Minecraft.getInstance();
        Object scr = mc.gui.screen();
        if (scr == lastScreen) return;
        lastScreen = scr;
        String what = scr == null ? "(closed)" : ((net.minecraft.client.gui.screens.Screen) scr).getTitle().getString()
            + " [" + scr.getClass().getSimpleName() + (scr instanceof AbstractContainerScreen<?> c ? ", id " + c.getMenu().containerId : "") + "]";
        history.addLast(new Seen(System.currentTimeMillis(), what));
        while (history.size() > 15) history.removeFirst();
    }

    private static String visible(String s) {
        StringBuilder sb = new StringBuilder();
        s.codePoints().forEach(c -> {
            if (Character.getType(c) == Character.FORMAT || Character.isISOControl(c)) sb.append(String.format("<U+%04X>", c));
            else sb.appendCodePoint(c);
        });
        return sb.toString();
    }

    private String container(AbstractContainerScreen<?> screen) {
        StringBuilder sb = new StringBuilder();
        Component title = screen.getTitle();
        sb.append("Title (plain):   ").append(title.getString().replaceAll("\\p{Cf}", "").strip()).append('\n');
        sb.append("Title (raw):     ").append(visible(title.getString())).append('\n');
        try {
            var json = net.minecraft.network.chat.ComponentSerialization.CODEC.encodeStart(
                mc.level.registryAccess().createSerializationContext(com.mojang.serialization.JsonOps.INSTANCE), title).getOrThrow();
            sb.append("Title (styled):  ").append(json).append('\n');
        } catch (Exception e) {
            sb.append("Title (styled):  (could not encode: ").append(e.getMessage()).append(")\n");
        }
        var menu = screen.getMenu();
        String type;
        try {
            type = String.valueOf(BuiltInRegistries.MENU.getKey(menu.getType()));
        } catch (Exception e) {
            type = "(none: player inventory)";
        }
        int own = 0, other = 0, filled = 0;
        for (Slot sl : menu.slots) {
            if (sl.container == mc.player.getInventory()) own++;
            else { other++; if (sl.hasItem()) filled++; }
        }
        sb.append("Menu type:       ").append(type).append("  (").append(menu.getClass().getSimpleName()).append(")\n");
        sb.append("Container id:    ").append(menu.containerId).append('\n');
        sb.append("Container slots: ").append(other).append(" (").append(other % 9 == 0 && other > 0 ? other / 9 + " rows, " : "")
            .append(filled).append(" filled), your inventory slots: ").append(own).append('\n');
        sb.append("Held (main):     ").append(brief(mc.player.getMainHandItem())).append('\n');
        sb.append("Held (offhand):  ").append(brief(mc.player.getOffhandItem())).append('\n');
        sb.append("Carried (mouse): ").append(brief(menu.getCarried())).append('\n');
        if (mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult bh && bh.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK)
            sb.append("Looking at:      ").append(BuiltInRegistries.BLOCK.getKey(mc.level.getBlockState(bh.getBlockPos()).getBlock()))
                .append(" at ").append(bh.getBlockPos().toShortString()).append('\n');
        if (com.sacdj.reachthrough.Backpacks.isBagMenu(screen)) sb.append("Matches:         a backpack / accessory bag title pattern\n");
        sb.append("Recent screens (oldest first):\n");
        long now = System.currentTimeMillis();
        for (Seen h : history) sb.append("  ").append(String.format("%6.1fs ago  ", (now - h.at()) / 1000.0)).append(h.what()).append('\n');
        return sb.toString();
    }

    private static String brief(ItemStack st) {
        if (st == null || st.isEmpty()) return "(nothing)";
        return st.getCount() + "x " + st.getHoverName().getString() + " (" + BuiltInRegistries.ITEM.getKey(st.getItem()) + ")";
    }

    /** Everything about one stack, human-readable first, full data last. */
    private String describe(ItemStack stack) {
        if (stack.isEmpty()) return "  (empty)\n";
        StringBuilder sb = new StringBuilder();
        sb.append("  id:    ").append(BuiltInRegistries.ITEM.getKey(stack.getItem())).append('\n');
        sb.append("  count: ").append(stack.getCount()).append('\n');
        sb.append("  name:  ").append(stack.getHoverName().getString()).append('\n');
        ItemLore lore = stack.get(DataComponents.LORE);
        if (lore != null && !lore.lines().isEmpty()) {
            sb.append("  lore:\n");
            for (Component l : lore.lines()) sb.append("    | ").append(l.getString()).append('\n');
        }
        if (stack.isDamageableItem()) sb.append("  durability: ").append(stack.getMaxDamage() - stack.getDamageValue()).append(" / ").append(stack.getMaxDamage()).append('\n');
        sb.append("  data (all components, SNBT):\n");
        try {
            Tag tag = ItemStack.CODEC.encodeStart(mc.level.registryAccess().createSerializationContext(NbtOps.INSTANCE), stack).getOrThrow();
            for (String l : pretty(tag.toString()).split("\n")) sb.append("    ").append(l).append('\n');
        } catch (Exception e) {
            sb.append("    (could not encode: ").append(e.getMessage()).append(")\n");
        }
        return sb.toString();
    }

    /** Indents SNBT so nested compounds/lists are readable (strings are left untouched). */
    private static String pretty(String snbt) {
        StringBuilder out = new StringBuilder();
        int depth = 0;
        boolean inString = false;
        char quote = 0;
        for (int i = 0; i < snbt.length(); i++) {
            char ch = snbt.charAt(i);
            if (inString) {
                out.append(ch);
                if (ch == '\\' && i + 1 < snbt.length()) out.append(snbt.charAt(++i));
                else if (ch == quote) inString = false;
                continue;
            }
            switch (ch) {
                case '"', '\'' -> { inString = true; quote = ch; out.append(ch); }
                case '{', '[' -> { depth++; out.append(ch).append('\n').append("  ".repeat(depth)); }
                case '}', ']' -> { depth = Math.max(0, depth - 1); out.append('\n').append("  ".repeat(depth)).append(ch); }
                case ',' -> out.append(ch).append('\n').append("  ".repeat(depth));
                default -> out.append(ch);
            }
        }
        return out.toString();
    }

    private void write(String where, List<String[]> entries, String kind) {
        File folder = new File(mc.gameDirectory, "mining-master/snapshots");
        folder.mkdirs();
        String time = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss").format(new Date());
        String safe = kind.replaceAll("[^A-Za-z0-9_-]+", "_").replaceAll("^_+|_+$", "");
        if (safe.isEmpty()) safe = "menu";
        if (safe.length() > 40) safe = safe.substring(0, 40);
        File file = new File(folder, safe + "_" + time + ".txt");

        StringBuilder sb = new StringBuilder();
        sb.append("Inventory snapshot ").append(time).append('\n');
        sb.append("Server: ").append(mc.getCurrentServer() != null ? mc.getCurrentServer().ip : "singleplayer").append('\n');
        sb.append("Screen: ").append(where).append('\n');
        sb.append("Items:  ").append(entries.size()).append("\n\n");
        for (String[] e : entries) sb.append("== ").append(e[0]).append(" ==\n").append(e[1]).append('\n');

        try {
            Files.writeString(file.toPath(), sb.toString(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            error("Couldn't save: %s", ex.getMessage());
            return;
        }
        Component link = Component.literal(file.getName()).withStyle(s -> s.withColor(ChatFormatting.AQUA).withUnderlined(true)
            .withClickEvent(new ClickEvent.OpenFile(file.getAbsolutePath())));
        info(Component.literal("Saved " + entries.size() + " item(s): ").append(link));
    }
}
