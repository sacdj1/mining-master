package com.sacdj.reachthrough.modules;

import com.mojang.blaze3d.platform.InputConstants;
import com.sacdj.reachthrough.ReachThroughAddon;
import com.sacdj.reachthrough.mixin.AbstractContainerScreenAccessor;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.KeybindSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;

/**
 * Dev: screenshots of an item's hover. The screen is told the mouse is still where it was when you pressed the key
 * (ScreenMouseMixin), so the tooltip stays up even when a capture re-lays-out the menu (Fabrishot renders the game at
 * a bigger size for a moment, which moves the menu out from under the real mouse). In a menu the spot is kept
 * relative to the slot you were over, so it follows the slot wherever the menu ends up.
 *
 * capture-key: pin, take the screenshot, unpin. pin-key: freeze the hover until pressed again (move the mouse
 * away, use any screenshot key).
 */
@Works(Works.Where.Anywhere)
public class HoverShot extends Module {
    public enum Mode { Fabrishot, Window }

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Keybind> captureKey = sgGeneral.add(new KeybindSetting.Builder()
        .name("capture-key")
        .description("Keep the hover where it is and take a screenshot. Works with menus open.")
        .defaultValue(Keybind.fromKey(299)) // F10
        .build());

    private final Setting<Mode> mode = sgGeneral.add(new EnumSetting.Builder<Mode>()
        .name("mode")
        .description("Fabrishot = its big size (its settings, 3840x2160 by default; needs the Fabrishot mod, else Window). Window = the normal screenshot at your window's size.")
        .defaultValue(Mode.Fabrishot)
        .build());

    private final Setting<Keybind> pinKey = sgGeneral.add(new KeybindSetting.Builder()
        .name("pin-key")
        .description("Freeze the hover where it is (the real mouse moves freely) until pressed again or the menu closes.")
        .defaultValue(Keybind.fromKey(297)) // F8
        .build());

    // the pinned spot: a slot and the offset from its corner (menus), else plain GUI coordinates
    private static Screen pinScreen;
    private static int pinSlot = -1, pinX, pinY;
    private static boolean capturing;
    private static int captureTicks;
    private boolean captureWas, pinWas;

    public HoverShot() {
        super(ReachThroughAddon.DEV_CATEGORY, "hover-shot", "Dev: screenshot an item's hover. Keeps the mouse (and the tooltip) where it was while the screenshot is taken, even at 4K with Fabrishot; or pin the hover.");
    }

    private boolean down(Keybind k) {
        if (k == null || !k.isSet() || mc.gui.screen() instanceof ChatScreen) return false;
        return k.isKey() ? InputConstants.isKeyDown(k.getValue()) : k.isPressed();
    }

    @Override
    public void onDeactivate() {
        unpin();
    }

    private static void unpin() {
        pinScreen = null;
        pinSlot = -1;
        capturing = false;
    }

    /** Remember where the mouse is now, relative to the hovered slot if there is one. */
    private boolean pinHere() {
        Screen scr = mc.gui.screen();
        if (scr == null) return false;
        var w = mc.getWindow();
        int mx = (int) mc.mouseHandler.getScaledXPos(w), my = (int) mc.mouseHandler.getScaledYPos(w);
        pinScreen = scr;
        pinSlot = -1;
        pinX = mx;
        pinY = my;
        if (scr instanceof AbstractContainerScreen<?> cs) {
            var acc = (AbstractContainerScreenAccessor) cs;
            Slot s = acc.reachthrough$hoveredSlot();
            if (s != null) {
                pinSlot = s.index;
                pinX = mx - (acc.reachthrough$leftPos() + s.x);
                pinY = my - (acc.reachthrough$topPos() + s.y);
            }
        }
        return true;
    }

    /** From ScreenMouseMixin: the mouse position the screen draws with. */
    public static int mouse(Screen scr, int v, boolean y) {
        if (pinScreen == null || scr != pinScreen) return v;
        if (pinSlot >= 0 && scr instanceof AbstractContainerScreen<?> cs && pinSlot < cs.getMenu().slots.size()) {
            var acc = (AbstractContainerScreenAccessor) cs;
            Slot s = cs.getMenu().slots.get(pinSlot);
            return y ? acc.reachthrough$topPos() + s.y + pinY : acc.reachthrough$leftPos() + s.x + pinX;
        }
        return y ? pinY : pinX;
    }

    private static Class<?> fabrishot() {
        try {
            return Class.forName("me.ramidzkh.fabrishot.Fabrishot");
        } catch (Throwable t) {
            return null;
        }
    }

    private static boolean fabrishotBusy() {
        Class<?> c = fabrishot();
        try {
            return c != null && (boolean) c.getMethod("isInCapture").invoke(null);
        } catch (Throwable t) {
            return false;
        }
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (pinScreen != null && mc.gui.screen() != pinScreen) unpin(); // menu closed or changed

        // a capture finished: let go (a few ticks in, so it has started)
        if (capturing && ++captureTicks > 3 && !fabrishotBusy()) {
            capturing = false;
            pinScreen = null;
            pinSlot = -1;
        }

        boolean p = down(pinKey.get());
        if (p && !pinWas) {
            if (pinScreen != null && !capturing) { unpin(); info("Hover unpinned."); }
            else if (pinHere()) info("Hover pinned: move the mouse freely, press again to let go.");
        }
        pinWas = p;

        boolean c = down(captureKey.get());
        if (c && !captureWas && !capturing) capture();
        captureWas = c;
    }

    private void capture() {
        boolean keep = pinScreen != null; // already pinned: stay pinned afterwards
        if (!keep && !pinHere()) {
            // no menu open: a plain screenshot
        }
        Class<?> f = mode.get() == Mode.Fabrishot ? fabrishot() : null;
        if (f != null) {
            try {
                f.getMethod("startCapture").invoke(null);
                if (!keep && pinScreen != null) { capturing = true; captureTicks = 0; }
                return;
            } catch (Throwable t) {
                warning("Fabrishot didn't take it (%s), taking a normal screenshot.", t.toString());
            }
        } else if (mode.get() == Mode.Fabrishot) {
            warning("Fabrishot isn't installed: taking a normal screenshot.");
        }
        // the normal screenshot reads the frame already drawn, with the hover where it is
        Screenshot.grab(mc, false); // what F2 does
        if (!keep) { pinScreen = null; pinSlot = -1; }
    }

    public static HoverShot get() {
        return Modules.get().get(HoverShot.class);
    }
}
