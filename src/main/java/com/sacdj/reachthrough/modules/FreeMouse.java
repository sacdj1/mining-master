package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.ReachThroughAddon;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;

/**
 * Dev: lets go of the mouse. The cursor is free to leave the window (OBS, other apps, a second monitor) and the
 * camera doesn't turn, while the game keeps running. Minecraft won't grab it back (clicking the window, closing a
 * menu, refocusing) until this is turned off - bind a key to it.
 */
@Works(Works.Where.Anywhere)
public class FreeMouse extends Module {
    private static volatile boolean free;

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Boolean> regrabOnOff = sgGeneral.add(new BoolSetting.Builder()
        .name("regrab-when-off")
        .description("Grab the mouse again (normal camera control) when this is turned off, if no menu is open.")
        .defaultValue(true)
        .build()
    );

    public FreeMouse() {
        super(ReachThroughAddon.DEV_CATEGORY, "free-mouse", "Dev: releases the mouse so it moves freely and the camera stays still, without opening a menu. Minecraft can't re-grab it until you turn this off.");
    }

    /** Checked by MouseHandlerMixin: block grabbing and camera turning. */
    public static boolean on() { return free; }

    @Override
    public void onActivate() {
        free = true;
        if (mc.mouseHandler.isMouseGrabbed()) mc.mouseHandler.releaseMouse();
    }

    @Override
    public void onDeactivate() {
        free = false;
        if (regrabOnOff.get() && mc.gui.screen() == null && mc.isWindowActive()) mc.mouseHandler.grabMouse();
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.mouseHandler.isMouseGrabbed()) mc.mouseHandler.releaseMouse(); // anything that slipped through
    }
}
