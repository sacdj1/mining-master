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
    private static Setting<WallMode> wallMode;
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
    /** Collision: walls stop the camera. Suffocate: the camera goes anywhere, but inside a block the screen shows only that block (like suffocating). */
    public enum WallMode { Collision, Suffocate }

    private FreecamCollision() {}

    /**
     * While Freecam is on: what your body is aiming at (vanilla's raycast from your own eyes and facing), or null when
     * Freecam is off. Attacks, mining and right-clicks use this instead of the camera's target, so Freecam never lets
     * you break or use something you couldn't from where you stand (behind a wall, out of sight).
     */
    public static net.minecraft.world.phys.HitResult bodyTarget() {
        Minecraft mc = Minecraft.getInstance();
        Freecam fc = Modules.get() == null ? null : Modules.get().get(Freecam.class);
        if (fc == null || !fc.isActive() || mc.player == null || mc.level == null) return null;
        return mc.player.raycastHitResult(1f, mc.player);
    }

    public static void install() {
        Freecam fc = Modules.get().get(Freecam.class);
        if (fc == null) return;
        SettingGroup g = fc.settings.createGroup("Collision");
        wallMode = g.add(new EnumSetting.Builder<WallMode>()
            .name("wall-mode")
            .description("Collision: the camera stops at walls. Suffocate: the camera flies through anything, but while it's inside a block your whole screen shows that block's texture, like when you suffocate, so you can't see through walls.")
            .defaultValue(WallMode.Collision)
            .build()
        );
        collision = g.add(new BoolSetting.Builder()
            .name("collision")
            .description("Collision wall-mode: Freecam stops at walls and slides along them, like walking. (Starting inside a block still lets you fly out.) Always on in the public build - it can't be switched off or bypassed there.")
            .defaultValue(true)
            .build()
        );
        size = g.add(new DoubleSetting.Builder()
            .name("collision-size")
            .description("Size of the camera's collision box in blocks. Smaller = fits through tighter gaps.")
            .defaultValue(0.4)
            .range(0.05, 1.8)
            .sliderRange(0.1, 1)
            .visible(() -> wallMode.get() == WallMode.Collision)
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
        // Collision only in this build: it can't be switched off, bypassed or swapped for Suffocate, so those settings aren't shown.
        java.util.Iterator<Setting<?>> it = g.iterator();
        while (it.hasNext()) {
            String n = it.next().name;
            if (n.equals("wall-mode") || n.equals("collision") || n.equals("bypass-key") || n.equals("bypass-mode") || n.equals("remember-toggle")) it.remove();
        }
        MeteorClient.EVENT_BUS.subscribe(new FreecamCollision.Listener());
    }

    /** True while Freecam is on in Suffocate mode (the camera's block covers the screen). */
    public static boolean suffocating() {
        if (wallMode == null || wallMode.get() != WallMode.Suffocate) return false;
        Freecam fc = Modules.get().get(Freecam.class);
        return fc != null && fc.isActive();
    }

    /** The block the camera is inside (anything solid within the camera's near-plane radius), or null. */
    public static net.minecraft.world.level.block.state.BlockState blockAtCamera() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return null;
        Vec3 cam = mc.gameRenderer.mainCamera().position();
        AABB near = new AABB(cam.x - 0.1, cam.y - 0.1, cam.z - 0.1, cam.x + 0.1, cam.y + 0.1, cam.z + 0.1);
        for (net.minecraft.core.BlockPos p : net.minecraft.core.BlockPos.betweenClosed(
                net.minecraft.core.BlockPos.containing(near.minX, near.minY, near.minZ),
                net.minecraft.core.BlockPos.containing(near.maxX, near.maxY, near.maxZ))) {
            net.minecraft.world.level.block.state.BlockState st = mc.level.getBlockState(p);
            // Same test vanilla uses for the player's own suffocation overlay.
            if (st.getRenderShape() != net.minecraft.world.level.block.RenderShape.INVISIBLE && st.isViewBlocking(mc.level, p, near)) return st;
        }
        return null;
    }

    public static final class Listener {
        /** Right-clicks while Freecam is on use what your body aims at, not the camera's target. */
        @EventHandler(priority = EventPriority.LOWEST)
        private void onUseTarget(meteordevelopment.meteorclient.events.entity.player.ItemUseCrosshairTargetEvent event) {
            net.minecraft.world.phys.HitResult body = bodyTarget();
            if (body != null) event.target = body;
        }

        @EventHandler(priority = EventPriority.LOWEST) // after Freecam's own tick has moved the camera
        private void onTick(TickEvent.Post event) {
            Minecraft mc = Minecraft.getInstance();
            if (collision == null || mc.level == null) return;
            Freecam fc = Modules.get().get(Freecam.class);
            boolean forced = forced();
            if (forced && !collision.get()) collision.set(true); // public build: can't be switched off
            if (forced && wallMode.get() != WallMode.Collision) wallMode.set(WallMode.Collision); // and no Suffocate mode
            if (wallMode.get() == WallMode.Suffocate) return; // no collision: the screen is covered inside blocks instead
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
