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
 * Auto Extract: when you open a chest yourself, everything not blacklisted moves into your inventory. Nothing else:
 * only the menu that opens right after you right-click a listed block, only chest/barrel/shulker-style menus, never
 * menus with GUI filler panes or a skipped title (small-caps titles included).
 */
public class AutoExtract extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgBlacklist = settings.createGroup("Blacklist");

    private final Setting<List<Block>> blocks = sgGeneral.add(new BlockListSetting.Builder()
        .name("blocks")
        .description("Only containers opened from these blocks are extracted (the block you were aiming at when it opened).")
        .defaultValue(Blocks.CHEST, Blocks.TRAPPED_CHEST, Blocks.BARREL)
        .build()
    );

    private final Setting<Integer> delay = sgGeneral.add(new IntSetting.Builder()
        .name("delay-ticks")
        .description("Ticks between taking stacks. 0 = everything at once.")
        .defaultValue(1)
        .range(0, 20)
        .sliderRange(0, 10)
        .build()
    );

    private final Setting<String> skipTitles = sgGeneral.add(new StringSetting.Builder()
        .name("skip-menu-titles")
        .description("Never take from menus whose title matches this regex (server menus that look like chests).")
        .defaultValue("(?i)sell|shop|store|buy|museum|item collection|processor|upgrade|bank|vault|menu|select|trade|craft")
        .build()
    );

    private final Setting<List<Item>> itemBlacklist = sgBlacklist.add(new ItemListSetting.Builder()
        .name("items")
        .description("Item types to leave in the chest.")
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

    public AutoExtract() {
        super(ReachThroughAddon.CATEGORY, "auto-extract", "When you open a chest, takes everything that isn't blacklisted.");
    }

    @Override
    public void onDeactivate() {
        seen = looting = null;
    }

    @EventHandler
    private void onTick(TickEvent.Post e) {
        if (mc.player == null || mc.gameMode == null || mc.level == null) return;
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
        }
        if (looting != scr) {
            // Give the server a few ticks to fill it, then check it's a real container, not a GUI.
            if (!candidate || ++openTicks < 3) return;
            candidate = false;
            if (!LootGuard.isLootContainer(scr, skipTitles.get())) return;
            looting = scr;
        }

        if (wait > 0) { wait--; return; }
        var pinv = mc.player.getInventory();
        int id = scr.getMenu().containerId;
        do {
            Slot next = null;
            for (Slot sl : scr.getMenu().slots) {
                if (sl.container == pinv || !sl.hasItem() || !wanted(sl.getItem())) continue;
                next = sl;
                break;
            }
            if (next == null || failStreak >= 3) { looting = null; return; }
            ItemStack before = next.getItem().copy();
            mc.gameMode.handleContainerInput(id, next.index, 0, ContainerInput.QUICK_MOVE, mc.player);
            ItemStack after = next.getItem();
            if (!after.isEmpty() && ItemStack.isSameItemSameComponents(before, after) && after.getCount() == before.getCount()) failStreak++;
            else failStreak = 0;
        } while (delay.get() == 0);
        wait = delay.get() - 1;
    }

    private boolean wanted(ItemStack st) {
        boolean listed = itemBlacklist.get().contains(st.getItem());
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
