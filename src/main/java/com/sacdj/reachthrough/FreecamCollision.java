package com.sacdj.reachthrough;

import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import com.mojang.blaze3d.platform.InputConstants;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.KeybindSetting;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.render.Freecam;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Adds a "collision" option to the client's own Freecam module (it shows up in Freecam's settings).
 * After Freecam moves its camera each tick, the step is redone with block collision, so the camera
 * slides along walls instead of passing through them.
 */
public final class FreecamCollision {
    private static Setting<Boolean> collision;
    private static Setting<Double> size;
    private static Setting<Keybind> bypassKey;
    private static Setting<BypassMode> bypassMode;
    private static Setting<Boolean> keepToggle, toggledState;
    private static boolean bypassToggled, wasDown;

    /** Collision can't be turned off or bypassed. */
    public static boolean forced() {
        return true;
    }

    public enum BypassMode { Hold, Toggle }

    private FreecamCollision() {}

    public static void install() {
        Freecam fc = Modules.get().get(Freecam.class);
        if (fc == null) return;
        SettingGroup g = fc.settings.createGroup("Collision");
        collision = g.add(new BoolSetting.Builder()
            .name("collision")
            .description("Freecam can't fly through blocks: it stops at walls and slides along them, like walking. (Starting inside a block still lets you fly out.) Always on in the public build - it can't be switched off or bypassed there.")
            .defaultValue(true)
            .build()
        );
        size = g.add(new DoubleSetting.Builder()
            .name("collision-size")
            .description("Size of the camera's collision box in blocks. Smaller = fits through tighter gaps.")
            .defaultValue(0.4)
            .range(0.05, 1.8)
            .sliderRange(0.1, 1)
            .visible(collision::get)
            .build()
        );
        bypassKey = g.add(new KeybindSetting.Builder()
            .name("bypass-key")
            .description("Fly through blocks while this key is held (or toggled), even with collision on. Does nothing in the public build.")
            .defaultValue(Keybind.fromKey(InputConstants.KEY_LALT))
            .visible(collision::get)
            .build()
        );
        bypassMode = g.add(new EnumSetting.Builder<BypassMode>()
            .name("bypass-mode")
            .description("Hold: no collision while the key is down. Toggle: press once to switch collision off, again to switch it back on.")
            .defaultValue(BypassMode.Hold)
            .visible(collision::get)
            .build()
        );
        keepToggle = g.add(new BoolSetting.Builder()
            .name("remember-toggle")
            .description("Toggle mode: keep the bypass on/off state when Freecam is turned off and on again (and across restarts).")
            .defaultValue(true)
            .visible(() -> collision.get() && bypassMode.get() == BypassMode.Toggle)
            .build()
        );
        toggledState = g.add(new BoolSetting.Builder()
            .name("bypass-toggled")
            .description("Saved toggle state (internal).")
            .defaultValue(false)
            .visible(() -> false)
            .build()
        );
        bypassToggled = keepToggle.get() && toggledState.get();
        MeteorClient.EVENT_BUS.subscribe(new FreecamCollision.Listener());
    }

    public static final class Listener {
        @EventHandler(priority = EventPriority.LOWEST) // after Freecam's own tick has moved the camera
        private void onTick(TickEvent.Post event) {
            Minecraft mc = Minecraft.getInstance();
            if (collision == null || mc.level == null) return;
            Freecam fc = Modules.get().get(Freecam.class);
            boolean forced = forced();
            if (forced && !collision.get()) collision.set(true); // public build: can't be switched off
            if (!collision.get()) return;
            if (fc == null || !fc.isActive()) {
                if (!keepToggle.get()) bypassToggled = false;
                else if (toggledState.get() != bypassToggled) bypassToggled = toggledState.get(); // config loaded after install
                wasDown = false;
                return;
            }

            boolean down = bypassKey.get().isSet() && bypassKey.get().isPressed() && mc.gui.screen() == null;
            if (down && !wasDown && bypassMode.get() == BypassMode.Toggle) {
                bypassToggled = !bypassToggled;
                if (keepToggle.get()) toggledState.set(bypassToggled);
            }
            wasDown = down;
            boolean bypass = bypassMode.get() == BypassMode.Hold ? down : bypassToggled;
            if (forced) bypass = false; // public build: no bypass
            if (bypass) return;

            Vec3 from = new Vec3(fc.prevPos.x, fc.prevPos.y, fc.prevPos.z);
            Vec3 move = new Vec3(fc.pos.x - from.x, fc.pos.y - from.y, fc.pos.z - from.z);
            if (move.lengthSqr() < 1e-10) return;

            double h = size.get() / 2;
            AABB box = new AABB(from.x - h, from.y - h, from.z - h, from.x + h, from.y + h, from.z + h);
            // Already inside a block (e.g. turned on underground): let it move so it can get out.
            if (mc.level.getBlockCollisions(null, box.deflate(1e-3)).iterator().hasNext()) return;

            Vec3 allowed = Entity.collideBoundingBox((Entity) null, move, box, mc.level, List.of());
            fc.pos.set(from.x + allowed.x, from.y + allowed.y, from.z + allowed.z);
        }
    }
}
