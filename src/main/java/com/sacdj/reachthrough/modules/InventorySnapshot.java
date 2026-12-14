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
            where = screen.getTitle().getString() + " (" + screen.getClass().getSimpleName() + ")";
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
        if (entries.isEmpty()) {
            error("No items to snapshot.");
            return;
        }
        write(where, entries, "inventory");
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
        File file = new File(folder, kind.replaceAll("[^A-Za-z0-9_-]", "_") + "_" + time + ".txt");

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
