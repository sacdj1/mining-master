package com.sacdj.reachthrough.modules;

import com.mojang.blaze3d.platform.InputConstants;
import com.sacdj.reachthrough.ReachThroughAddon;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.mixin.KeyMappingAccessor;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;

import java.util.ArrayList;
import java.util.List;

/**
 * GUI Move: walk (and jump / sprint / sneak) while a menu is open. Each tick the movement keys follow the physical
 * keys. Never while you type: chat, signs, any focused text box (e.g. the GUI Helpers search bar).
 */
@Works(Works.Where.Anywhere)
public class GuiMove extends Module {
    public enum Screens { ContainersOnly, AllMenus }

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Screens> screens = sgGeneral.add(new EnumSetting.Builder<Screens>()
        .name("screens")
        .description("ContainersOnly: chests, your inventory, server menus. AllMenus: also the pause menu, options, Asteroid's GUI...")
        .defaultValue(Screens.ContainersOnly)
        .build());

    private final Setting<Boolean> jump = sgGeneral.add(new BoolSetting.Builder().name("jump").description("Jump key works in menus.").defaultValue(true).build());
    private final Setting<Boolean> sprint = sgGeneral.add(new BoolSetting.Builder().name("sprint").description("Sprint key works in menus.").defaultValue(true).build());
    private final Setting<Boolean> sneak = sgGeneral.add(new BoolSetting.Builder().name("sneak").description("Sneak key works in menus.").defaultValue(false).build());

    /** Keys we pressed, so they get let go when a menu closes or the module turns off. */
    private final List<KeyMapping> held = new ArrayList<>();

    public GuiMove() {
        super(ReachThroughAddon.CATEGORY, "gui-move", "Walk, jump and sprint while a menu is open (not while typing).");
    }

    @Override
    public void onDeactivate() {
        release();
    }

    private void release() {
        for (KeyMapping k : held) k.setDown(false);
        held.clear();
    }

    /**
     * A menu is opening. Vanilla lets go of every key then, but Asteroid leaves the four movement keys held, so you'd
     * keep walking in your inventory. Without GUI Move on (for this menu) they're let go of here, like in vanilla.
     */
    public static void onOpenScreen(Screen s) {
        var mc = net.minecraft.client.Minecraft.getInstance();
        if (s == null || mc.options == null) return;
        GuiMove g = meteordevelopment.meteorclient.systems.modules.Modules.get().get(GuiMove.class);
        if (g != null && g.isActive() && g.allowed(s)) return;
        mc.options.keyUp.setDown(false);
        mc.options.keyDown.setDown(false);
        mc.options.keyLeft.setDown(false);
        mc.options.keyRight.setDown(false);
    }

    private boolean allowed(Screen s) {
        if (s == null || s instanceof ChatScreen || s instanceof net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen) return false;
        if (s.getFocused() instanceof EditBox) return false; // typing in a text box
        if (s instanceof AbstractContainerScreen<?> c) return !MenuSearch.typing(c);
        return screens.get() == Screens.AllMenus;
    }

    @EventHandler(priority = EventPriority.HIGH)
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null) return;
        Screen s = mc.gui.screen();
        if (s == null) { held.clear(); return; } // back in game: the keys are the game's own again
        if (!allowed(s)) { release(); return; }
        var o = mc.options;
        follow(o.keyUp);
        follow(o.keyDown);
        follow(o.keyLeft);
        follow(o.keyRight);
        if (jump.get()) follow(o.keyJump);
        if (sprint.get()) follow(o.keySprint);
        if (sneak.get()) follow(o.keyShift);
    }

    /** The mapping is down exactly while its (keyboard) key is physically held. */
    private void follow(KeyMapping k) {
        InputConstants.Key key = ((KeyMappingAccessor) k).meteor$getKey();
        if (key == null || key.getType() != InputConstants.Type.KEYBOARD || key.getValue() < 0) return;
        boolean down = InputConstants.isKeyDown(key.getValue());
        k.setDown(down);
        if (down && !held.contains(k)) held.add(k);
        else if (!down) held.remove(k);
    }
}
