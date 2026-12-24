package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.Notices;
import com.sacdj.reachthrough.ReachThroughAddon;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Clear Slots: keeps marked inventory slots empty. Items in them are moved to a free slot that isn't marked, or
 * dropped when there is no room (Always, default), or only when you press clear-key (OnKeypress).
 * Mark / unmark a slot by hovering it in any inventory screen and pressing mark-key (default: Z), or type
 * the numbers in the slots setting. Marked slots get red corner brackets in menus, and on the hotbar with
 * show-marks Always (kept to the corners so Item Info's tints and frames stay readable).
 * Slot numbers: 1-9 = hotbar, 10-36 = inventory rows (top-left first).
 */
@Works(Works.Where.Anywhere)
@PlotSwitch(PlotSwitch.Mode.On)
public class ClearSlots extends Module {
    public enum MoveTo { InventoryFirst, HotbarFirst, InventoryOnly, HotbarOnly }
    public enum MarkDisplay { Off, InMenus, Always }

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgFilter = settings.createGroup("Filter");
    private final SettingGroup sgHold = settings.createGroup("Hold On To Anyway");
    private final SettingGroup sgMarks = settings.createGroup("Marking");

    private final Setting<Keybind> clearKey = sgGeneral.add(new KeybindSetting.Builder()
        .name("clear-key")
        .description("Press to empty the marked slots once (works with your inventory open too).")
        .defaultValue(Keybind.fromKey(com.mojang.blaze3d.platform.InputConstants.KEY_X))
        .build()
    );

    private final Setting<String> slots = sgGeneral.add(new StringSetting.Builder()
        .name("slots")
        .description("Marked slots, e.g. \"9\" or \"8, 9, 28-36\". 1-9 = hotbar, 10-36 = inventory (top row 10-18, bottom row 28-36). mark-key over a slot adds / removes it here.")
        .defaultValue("9")
        .onChanged(v -> parsedFor = null)
        .build()
    );

    private final Setting<MoveTo> moveTo = sgGeneral.add(new EnumSetting.Builder<MoveTo>()
        .name("move-to")
        .description("Where items are moved: the inventory or hotbar first, or only the inventory / only the hotbar.")
        .defaultValue(MoveTo.InventoryFirst)
        .build()
    );

    private final Setting<Boolean> drop = sgGeneral.add(new BoolSetting.Builder()
        .name("drop-if-no-space")
        .description("Drop the item out of your inventory when there is no free slot to move it to.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> delay = sgGeneral.add(new IntSetting.Builder()
        .name("delay")
        .description("Ticks between moves (one stack per move). 0 = a move every tick.")
        .defaultValue(1)
        .range(0, 40)
        .sliderRange(0, 20)
        .build()
    );

    private final Setting<Boolean> inInventory = sgGeneral.add(new BoolSetting.Builder()
        .name("work-in-inventory")
        .description("Also act while your own inventory screen (E) is open. Other menus (chests, shops) are never touched.")
        .defaultValue(true)
        .build()
    );

    public enum ChatOutput { All, WarningsOnly, Nothing }

    private final Setting<ChatOutput> chat = sgGeneral.add(new EnumSetting.Builder<ChatOutput>()
        .name("chat-messages")
        .description("What Clear Slots says in chat. All: drops, warnings and the on/off message. WarningsOnly: only when a slot keeps refilling and gets left alone. Nothing: silent.")
        .defaultValue(ChatOutput.All)
        .build()
    );

    private final Setting<List<Item>> holdItems = sgHold.add(new ItemListSetting.Builder()
        .name("hold-items")
        .description("Item types that stay where they are, even in a marked slot.")
        .defaultValue(new ArrayList<>())
        .build()
    );

    private final Setting<List<String>> holdNames = sgHold.add(new StringListSetting.Builder()
        .name("hold-names")
        .description("Items whose name contains any of these (any case) stay where they are. Start with re: for a regex, e.g. re:pickaxe|drill")
        .defaultValue(new ArrayList<>())
        .build()
    );

    private final Setting<List<String>> holdIds = sgHold.add(new StringListSetting.Builder()
        .name("hold-ids")
        .description("DiamondFire item ids (hypercube:id, e.g. compressed_perfect_ruby) that stay where they are. Steadier than names.")
        .defaultValue(new ArrayList<>())
        .build()
    );

    private final Setting<String> keepRegex = sgHold.add(new StringSetting.Builder()
        .name("allowed-items")
        .description("Also stays: items whose name matches this regex (case-insensitive), e.g. \"pickaxe|drill\". Empty = off.")
        .defaultValue("")
        .build()
    );

    private final Setting<String> neverDropRegex = sgFilter.add(new StringSetting.Builder()
        .name("never-drop")
        .description("Items whose name matches this (regex, case-insensitive) are only ever moved, never dropped, e.g. \"gemstone|rare\". Empty = anything may be dropped.")
        .defaultValue("")
        .build()
    );

    private final Setting<Keybind> markKey = sgMarks.add(new KeybindSetting.Builder()
        .name("mark-key")
        .description("Hover one of your inventory slots (in any menu) and press this to mark / unmark it for clearing. A key or a mouse button; it isn't passed on to the game or the server. Unbound = only the slots setting.")
        .defaultValue(Keybind.fromKey(com.mojang.blaze3d.platform.InputConstants.KEY_Z)) // not middle mouse: Inventory Tweaks sorts on that
        .build()
    );

    private final Setting<MarkDisplay> showMarks = sgMarks.add(new EnumSetting.Builder<MarkDisplay>()
        .name("show-marks")
        .description("Red corner brackets on marked slots. InMenus = only in inventory screens. Always = also on the hotbar while playing.")
        .defaultValue(MarkDisplay.Always)
        .build()
    );

    private final Setting<Boolean> hudMarks = sgMarks.add(new BoolSetting.Builder()
        .name("inventory-hud-marks")
        .description("Also show the brackets on the Inventory HUD element (unless show-marks is Off).")
        .defaultValue(true)
        .build()
    );

    private final Setting<SettingColor> markColor = sgMarks.add(new ColorSetting.Builder()
        .name("mark-color")
        .defaultValue(new SettingColor(255, 60, 60, 220))
        .visible(() -> showMarks.get() != MarkDisplay.Off)
        .build()
    );

    private String parsedFor;
    /** OnKeypress: a clearing pass is running (until every marked slot is empty or nothing more can be done). */
    private boolean pass;
    private boolean keyWasDown;
    private final BitSet clear = new BitSet(36);
    private int wait;
    /** The last slot we moved/dropped from and what was in it, to see if the server put it back. */
    private int lastSlot = -1;
    private ItemStack lastStack = ItemStack.EMPTY;
    private final int[] fails = new int[36];
    /** Per slot: when we last moved this exact stack out of it (a stack that comes back soon after counts as put back). */
    private final long[] movedAt = new long[36];
    private final ItemStack[] movedStack = new ItemStack[36];
    private final int[] putBack = new int[36];
    /** Slots the server keeps refilling (a plot that blocks inventory clicks): left alone until their item changes. */
    private final java.util.Map<Integer, ItemStack> stuck = new java.util.HashMap<>();

    public ClearSlots() {
        super(ReachThroughAddon.CATEGORY, "clear-slots", "Keeps marked slots empty (hover a slot and press mark-key to mark it): items are moved to a free slot, or dropped if there's no room.");
    }

    /** Slot index (0-8 hotbar, 9-35 main) -> kept clear. */
    private BitSet clearSlots() {
        String s = slots.get();
        if (s.equals(parsedFor)) return clear;
        clear.clear();
        for (String part : s.split("[,;\\s]+")) {
            if (part.isBlank()) continue;
            try {
                String[] ab = part.split("-", 2);
                int a = Integer.parseInt(ab[0].trim()), b = ab.length > 1 ? Integer.parseInt(ab[1].trim()) : a;
                for (int n = Math.max(1, Math.min(a, b)); n <= Math.min(36, Math.max(a, b)); n++) clear.set(n - 1);
            } catch (NumberFormatException ignored) {}
        }
        parsedFor = s;
        return clear;
    }

    private static boolean nameMatches(String regex, ItemStack stack) {
        if (regex.isBlank()) return false;
        try {
            return Pattern.compile(regex, Pattern.CASE_INSENSITIVE).matcher(stack.getHoverName().getString()).find();
        } catch (PatternSyntaxException e) {
            return false;
        }
    }

    private int[] order() {
        return switch (moveTo.get()) {
            case InventoryFirst -> range(9, 36, 0, 9);
            case HotbarFirst -> range(0, 9, 9, 36);
            case InventoryOnly -> range(9, 36, 0, 0);
            case HotbarOnly -> range(0, 9, 0, 0);
        };
    }

    /** Where slot from's stack goes: first a matching stack that has room (so no free slot is used up), then a free slot. */
    private int target(Inventory inv, BitSet keep, int from, ItemStack stack) {
        int[] order = order();
        for (int i : order) {
            ItemStack s = inv.getItem(i);
            if (i != from && !keep.get(i) && !s.isEmpty() && s.getCount() < s.getMaxStackSize() && ItemStack.isSameItemSameComponents(s, stack)) return i;
        }
        for (int i : order) if (!keep.get(i) && inv.getItem(i).isEmpty()) return i;
        return -1;
    }

    /** Inventory index (0-8 hotbar, 9-35 main) -> slot number in the player's inventory menu. */
    private static int menuSlot(int i) {
        return i < 9 ? 36 + i : i;
    }

    /**
     * Moves inventory slot from to slot to in as few clicks as it can: one number-key swap when either side is a hotbar
     * slot and the target is empty, else pick up, put down, and put any rest back.
     */
    private void move(Inventory inv, int from, int to) {
        var menu = mc.player.inventoryMenu;
        int id = menu.containerId;
        boolean empty = inv.getItem(to).isEmpty();
        if (empty && from < 9) mc.gameMode.handleContainerInput(id, menuSlot(to), from, ContainerInput.SWAP, mc.player);
        else if (empty && to < 9) mc.gameMode.handleContainerInput(id, menuSlot(from), to, ContainerInput.SWAP, mc.player);
        else {
            mc.gameMode.handleContainerInput(id, menuSlot(from), 0, ContainerInput.PICKUP, mc.player);
            mc.gameMode.handleContainerInput(id, menuSlot(to), 0, ContainerInput.PICKUP, mc.player);
            if (!menu.getCarried().isEmpty()) mc.gameMode.handleContainerInput(id, menuSlot(from), 0, ContainerInput.PICKUP, mc.player);
        }
    }

    private static int[] range(int a, int b, int c, int d) {
        int[] r = new int[(b - a) + (d - c)];
        int k = 0;
        for (int i = a; i < b; i++) r[k++] = i;
        for (int i = c; i < d; i++) r[k++] = i;
        return r;
    }

    private boolean clearKeyDown() {
        Keybind k = clearKey.get();
        if (!k.isSet() || mc.gui.screen() instanceof net.minecraft.client.gui.screens.ChatScreen) return false;
        return k.isKey() ? com.mojang.blaze3d.platform.InputConstants.isKeyDown(k.getValue()) : k.isPressed();
    }

    private boolean held(ItemStack stack) {
        if (holdItems.get().contains(stack.getItem()) || nameMatches(keepRegex.get(), stack) || com.sacdj.reachthrough.ItemIds.listed(stack, holdIds.get())) return true;
        String name = stack.getHoverName().getString();
        String low = name.toLowerCase(java.util.Locale.ROOT);
        for (String n : holdNames.get()) {
            if (n.isBlank()) continue;
            if (n.startsWith("re:") ? nameMatches(n.substring(3), stack) : low.contains(n.toLowerCase(java.util.Locale.ROOT))) return true;
        }
        return false;
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.player == null || mc.gameMode == null) return;
        boolean down = clearKeyDown();
        if (down && !keyWasDown) pass = true;
        keyWasDown = down;
        if (!pass) return; // only ever on a key press, never on its own
        if (wait > 0) { wait--; return; }
        var screen = mc.gui.screen();
        if (screen != null && !(inInventory.get() && screen instanceof InventoryScreen)) return;
        if (!mc.player.containerMenu.getCarried().isEmpty()) return; // don't fight the player's cursor
        Inventory inv = mc.player.getInventory();
        // Did the last move/drop stick? If the server put the same stack straight back, don't keep clicking
        // forever (that spams inventory clicks and makes the inventory lock up / lag): give up on that slot.
        if (lastSlot >= 0) {
            if (ItemStack.matches(inv.getItem(lastSlot), lastStack)) {
                if (++fails[lastSlot] >= 2) {
                    stuck.put(lastSlot, lastStack.copy());
                    fails[lastSlot] = 0;
                    if (chat.get() != ChatOutput.Nothing) Notices.warn(this, "Leaving slot %d alone: the server keeps putting %s back.", lastSlot + 1, lastStack.getHoverName().getString());
                }
            } else fails[lastSlot] = 0;
            lastSlot = -1;
        }
        BitSet keep = clearSlots();
        for (int i = keep.nextSetBit(0); i >= 0 && i < 36; i = keep.nextSetBit(i + 1)) {
            ItemStack stack = inv.getItem(i);
            ItemStack gaveUp = stuck.get(i);
            if (gaveUp != null) {
                if (ItemStack.matches(stack, gaveUp)) continue;
                stuck.remove(i); // something else is in it now: try again
            }
            if (stack.isEmpty() || held(stack)) continue;
            // The same stack back in the slot soon after we moved it: the server put it back (its answer can come after
            // the next tick's check above, with a short delay). Twice in a row = leave the slot alone.
            long now = System.currentTimeMillis();
            if (movedStack[i] != null && now - movedAt[i] < 2000 && ItemStack.matches(stack, movedStack[i])) {
                if (++putBack[i] >= 2) {
                    stuck.put(i, stack.copy());
                    putBack[i] = 0;
                    movedStack[i] = null;
                    if (chat.get() != ChatOutput.Nothing) Notices.warn(this, "Leaving slot %d alone: the server keeps putting %s back.", i + 1, stack.getHoverName().getString());
                    continue;
                }
            } else putBack[i] = 0;
            int to = target(inv, keep, i, stack);
            if (to >= 0) {
                move(inv, i, to);
            } else if (drop.get() && !nameMatches(neverDropRegex.get(), stack)) {
                if (chat.get() == ChatOutput.All) Notices.info(this, "Dropped %s x%d from slot %d (no free slot).", stack.getHoverName().getString(), stack.getCount(), i + 1);
                InvUtils.drop().slot(i);
            } else {
                continue;
            }
            lastSlot = i;
            lastStack = stack.copy();
            movedAt[i] = now;
            movedStack[i] = stack.copy();
            wait = delay.get();
            return;
        }
        pass = false; // nothing (more) to do: the keypress pass is over
    }

    // ------------------------------------------------------------------ marking

    private static ClearSlots get() {
        var m = meteordevelopment.meteorclient.systems.modules.Modules.get();
        return m == null ? null : m.get(ClearSlots.class);
    }

    /** Inventory index (0-35) of a player-inventory slot, or -1. */
    private int invIndex(net.minecraft.world.inventory.Slot slot) {
        if (slot == null || mc.player == null || slot.container != mc.player.getInventory()) return -1;
        int i = slot.getContainerSlot();
        return i >= 0 && i < 36 ? i : -1;
    }

    /** mark-key is a mouse button, clicked over one of your slots (empty ones too): mark / unmark it. True = click used. */
    @Override
    public void sendToggledMsg() {
        if (chat.get() == ChatOutput.All) super.sendToggledMsg();
    }

    public static boolean onMouseClicked(net.minecraft.world.inventory.Slot hovered, int button) {
        ClearSlots cs = get();
        if (cs == null || !cs.isActive() || hovered == null) return false;
        Keybind k = cs.markKey.get();
        if (!k.isSet() || k.isKey() || k.getValue() != button) return false;
        return cs.toggle(hovered);
    }

    /** mark-key is a keyboard key, pressed in a menu over one of your slots: mark / unmark it. True = key used. */
    public static boolean onKeyPressed(net.minecraft.world.inventory.Slot hovered, net.minecraft.client.input.KeyEvent event) {
        ClearSlots cs = get();
        if (cs == null || !cs.isActive()) return false;
        Keybind k = cs.markKey.get();
        if (!k.isSet() || !k.isKey() || !k.matches(event)) return false;
        return cs.toggle(hovered);
    }

    private boolean toggle(net.minecraft.world.inventory.Slot slot) {
        int i = invIndex(slot);
        if (i < 0) return false;
        BitSet set = (BitSet) clearSlots().clone();
        set.flip(i);
        slots.set(format(set));
        return true;
    }

    /** "1-3, 9, 28-36" from the marked indices. */
    private static String format(BitSet set) {
        StringBuilder sb = new StringBuilder();
        for (int a = set.nextSetBit(0); a >= 0 && a < 36; ) {
            int b = a;
            while (b + 1 < 36 && set.get(b + 1)) b++;
            if (sb.length() > 0) sb.append(", ");
            sb.append(a + 1);
            if (b > a) sb.append('-').append(b + 1);
            a = set.nextSetBit(b + 1);
        }
        return sb.toString();
    }

    /** Red corner brackets on a marked slot in a menu (after the item, so they stay visible). */
    public static void drawMark(net.minecraft.client.gui.GuiGraphicsExtractor g, net.minecraft.world.inventory.Slot slot) {
        ClearSlots cs = get();
        if (cs == null || !cs.isActive() || cs.showMarks.get() == MarkDisplay.Off) return;
        int i = cs.invIndex(slot);
        if (i < 0 || !cs.clearSlots().get(i)) return;
        cs.brackets(g, slot.x, slot.y);
    }

    /** show-marks Always: the same brackets on marked hotbar slots while playing. */
    public static void drawHotbarMark(net.minecraft.client.gui.GuiGraphicsExtractor g, ItemStack stack, int x, int y) {
        ClearSlots cs = get();
        if (cs == null || !cs.isActive() || cs.showMarks.get() != MarkDisplay.Always || cs.mc.player == null) return;
        // Which hotbar slot this is, from where it's drawn (slot i's item sits at width/2 - 88 + 20i, the same height
        // for all nine). Not from the item: every empty slot holds the same EMPTY stack, and marked slots are often empty.
        int left = g.guiWidth() / 2 - 88;
        int i = Math.floorDiv(x - left, 20);
        if (i < 0 || i > 8 || x - left - i * 20 != 0) {
            // not where we expect (another mod moved the hotbar): fall back to the item, which works for full slots
            i = -1;
            Inventory inv = cs.mc.player.getInventory();
            if (!stack.isEmpty()) for (int k = 0; k < 9; k++) if (inv.getItem(k) == stack) { i = k; break; }
            if (i < 0) return;
        }
        if (cs.clearSlots().get(i)) cs.brackets(g, x, y);
    }

    /** Inventory HUD element: brackets on marked inventory slot invIndex (9-35) drawn at x, y (the item's corner), scaled. */
    public static void drawHudMark(net.minecraft.client.gui.GuiGraphicsExtractor g, int invIndex, int x, int y, float scale) {
        ClearSlots cs = get();
        if (cs == null || !cs.isActive() || cs.showMarks.get() == MarkDisplay.Off || !cs.hudMarks.get()) return;
        if (!cs.clearSlots().get(invIndex)) return;
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(scale, scale);
        cs.brackets(g, 0, 0);
        g.pose().popMatrix();
    }

    private void brackets(net.minecraft.client.gui.GuiGraphicsExtractor g, int itemX, int itemY) {
        int c = markColor.get().getPacked(), x = itemX - 1, y = itemY - 1, s = 18, l = 4;
        g.fill(x, y, x + l, y + 1, c);             g.fill(x, y, x + 1, y + l, c);                 // top-left
        g.fill(x + s - l, y, x + s, y + 1, c);     g.fill(x + s - 1, y, x + s, y + l, c);         // top-right
        g.fill(x, y + s - 1, x + l, y + s, c);     g.fill(x, y + s - l, x + 1, y + s, c);         // bottom-left
        g.fill(x + s - l, y + s - 1, x + s, y + s, c); g.fill(x + s - 1, y + s - l, x + s, y + s, c); // bottom-right
    }
}
