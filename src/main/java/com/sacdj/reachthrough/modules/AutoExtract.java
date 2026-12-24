package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.ReachThroughAddon;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BlockListSetting;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.ItemListSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.StringListSetting;
import meteordevelopment.meteorclient.settings.StringSetting;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Extract Key: in a chest you opened yourself, press the key and everything not blacklisted moves into your
 * inventory, one stack at a time at a human pace. Never on its own, and nothing else:
 * only the menu that opens right after you right-click a listed block, only chest/barrel/shulker-style menus, never
 * menus with GUI filler panes or a skipped title (small-caps titles included). Only on the Mining Masters plot.
 */
@Works(Works.Where.MiningMasters)
public class AutoExtract extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgBlacklist = settings.createGroup("Blacklist");

    private final Setting<List<Block>> blocks = sgGeneral.add(new BlockListSetting.Builder()
        .name("blocks")
        .description("Only containers opened from these blocks are extracted (the block you were aiming at when it opened).")
        .defaultValue(Blocks.CHEST, Blocks.TRAPPED_CHEST, Blocks.BARREL)
        .build()
    );

    private final Setting<meteordevelopment.meteorclient.utils.misc.Keybind> extractKey = sgGeneral.add(new meteordevelopment.meteorclient.settings.KeybindSetting.Builder()
        .name("key")
        .description("Press it with a chest open to take everything (that isn't blacklisted).")
        .defaultValue(meteordevelopment.meteorclient.utils.misc.Keybind.fromKey(com.mojang.blaze3d.platform.InputConstants.KEY_R))
        .build()
    );

    private final Setting<Integer> delay = sgGeneral.add(new IntSetting.Builder()
        .name("delay-ticks")
        .description("About this many ticks between stacks (it varies a little, like clicking by hand). At least 2.")
        .defaultValue(3)
        .range(2, 20)
        .sliderRange(2, 10)
        .build()
    );

    private final Setting<Integer> perTick = sgGeneral.add(new IntSetting.Builder()
        .name("stacks-per-move")
        .description("How many stacks each move takes.")
        .defaultValue(1)
        .range(1, 27)
        .sliderRange(1, 9)
        .build()
    );

    private final Setting<String> skipTitles = sgGeneral.add(new StringSetting.Builder()
        .name("skip-menu-titles")
        .description("Never take from menus whose title matches this regex (server menus that look like chests).")
        .defaultValue("(?i)sell|shop|store|buy|museum|collection|processor|upgrade|bank|vault|menu|select|trade|craft")
        .build()
    );

    private final Setting<List<Item>> itemBlacklist = sgBlacklist.add(new ItemListSetting.Builder()
        .name("items")
        .description("Item types to leave in the chest.")
        .defaultValue(new ArrayList<>())
        .build()
    );

    private final Setting<List<String>> idBlacklist = sgBlacklist.add(new StringListSetting.Builder()
        .name("ids")
        .description("DiamondFire item ids (hypercube:id, e.g. compressed_perfect_ruby) to leave in the chest. Steadier than names.")
        .defaultValue(new ArrayList<>())
        .build()
    );

    private final Setting<List<String>> nameBlacklist = sgBlacklist.add(new StringListSetting.Builder()
        .name("names")
        .description("Leave items whose name contains any of these (any case). Start with re: for a regex, e.g. re:^Dirt$")
        .defaultValue(new ArrayList<>())
        .build()
    );

    private final Setting<Boolean> invert = sgBlacklist.add(new BoolSetting.Builder()
        .name("whitelist-mode")
        .description("Flip it: ONLY take items on the lists above.")
        .defaultValue(false)
        .build()
    );

    private AbstractContainerScreen<?> seen, looting;
    private boolean aimedAtLootBlock, candidate;
    private int openTicks;
    private int wait, failStreak;
    private boolean started, keyWasDown;
    private final java.util.Random rng = new java.util.Random();

    private boolean extractKeyDown() {
        meteordevelopment.meteorclient.utils.misc.Keybind k = extractKey.get();
        if (!k.isSet()) return false;
        return k.isKey() ? com.mojang.blaze3d.platform.InputConstants.isKeyDown(k.getValue()) : k.isPressed();
    }

    public AutoExtract() {
        super(ReachThroughAddon.CATEGORY, "extract-key", "Press the key in a chest to take everything that isn't blacklisted. Only on the Mining Masters plot.",
            "auto-extract"); // its old name, still found by search
    }

    @Override
    public void onDeactivate() {
        seen = looting = null;
    }

    @EventHandler
    private void onTick(TickEvent.Post e) {
        if (mc.player == null || mc.gameMode == null || mc.level == null || !com.sacdj.reachthrough.ServerInfo.onPlot()) return;
        if (!(mc.gui.screen() instanceof AbstractContainerScreen<?> scr) || scr instanceof InventoryScreen) {
            seen = looting = null;
            // Remember what you were aiming at right before a screen opens.
            aimedAtLootBlock = mc.gui.screen() == null && mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                && blocks.get().contains(mc.level.getBlockState(hit.getBlockPos()).getBlock());
            return;
        }
        if (scr != seen) {
            // A new menu. Only the first one after right-clicking a listed block counts: a menu that replaces it
            // (crafting, shop, ...) without closing first must not inherit the aim.
            seen = scr;
            candidate = aimedAtLootBlock;
            aimedAtLootBlock = false;
            openTicks = 0;
            looting = null;
            wait = 0;
            failStreak = 0;
            started = false;
        }
        boolean down = extractKeyDown();
        boolean pressed = down && !keyWasDown;
        keyWasDown = down;
        if (looting != scr) {
            // Give the server a few ticks to fill it, then check it's a real container, not a GUI.
            if (!candidate || ++openTicks < 3) return;
            candidate = false;
            if (!LootGuard.isLootContainer(scr, skipTitles.get())) return;
            looting = scr;
        }
        if (pressed) started = true;
        if (!started) return;

        if (wait > 0) { wait--; return; }
        var pinv = mc.player.getInventory();
        int id = scr.getMenu().containerId;
        int budget = delay.get() == 0 ? Integer.MAX_VALUE : perTick.get();
        for (int n = 0; n < budget; n++) {
            // the next wanted stack that has room in your inventory (one that doesn't fit is skipped, not waited on)
            Slot next = null;
            for (Slot sl : scr.getMenu().slots) {
                if (sl.container == pinv || !sl.hasItem() || !wanted(sl.getItem()) || !fits(pinv, sl.getItem())) continue;
                next = sl;
                break;
            }
            if (next == null || failStreak >= 3) { started = false; failStreak = 0; return; }
            ItemStack before = next.getItem().copy();
            mc.gameMode.handleContainerInput(id, next.index, 0, ContainerInput.QUICK_MOVE, mc.player);
            ItemStack after = next.getItem();
            if (!after.isEmpty() && ItemStack.isSameItemSameComponents(before, after) && after.getCount() == before.getCount()) failStreak++;
            else failStreak = 0;
        }
        wait = Math.max(1, delay.get() - 1 + rng.nextInt(3) - 1);
    }

    /** Room for at least part of this stack: a free slot, or a matching stack that isn't full. */
    private static boolean fits(net.minecraft.world.entity.player.Inventory inv, ItemStack st) {
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty() || (s.getCount() < s.getMaxStackSize() && ItemStack.isSameItemSameComponents(s, st))) return true;
        }
        return false;
    }

    private boolean wanted(ItemStack st) {
        boolean listed = itemBlacklist.get().contains(st.getItem()) || com.sacdj.reachthrough.ItemIds.listed(st, idBlacklist.get());
        if (!listed) {
            String name = st.getHoverName().getString();
            String low = name.toLowerCase(Locale.ROOT);
            for (String n : nameBlacklist.get()) {
                if (n.isBlank()) continue;
                if (n.startsWith("re:") ? find(n.substring(3), name) : low.contains(n.toLowerCase(Locale.ROOT))) { listed = true; break; }
            }
        }
        return invert.get() == listed;
    }

    private static boolean find(String regex, String text) {
        if (regex == null || regex.isBlank()) return false;
        try {
            return Pattern.compile(regex).matcher(text).find();
        } catch (Exception e) {
            return false;
        }
    }
}
