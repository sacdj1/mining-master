package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.ReachThroughAddon;
import com.sacdj.reachthrough.ThickBox;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.ColorSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Entity Selection: like Asteroid's Block Selection, but for the entity under your crosshair: a box (sides and / or
 * outline) around its hitbox, following it smoothly, with an optional thick outline.
 */
@Works(Works.Where.Anywhere)
public class EntitySelection extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<ShapeMode> shapeMode = sgGeneral.add(new EnumSetting.Builder<ShapeMode>()
        .name("shape-mode")
        .description("How the box is drawn.")
        .defaultValue(ShapeMode.Both)
        .build());

    private final Setting<SettingColor> sideColor = sgGeneral.add(new ColorSetting.Builder()
        .name("side-color")
        .defaultValue(new SettingColor(255, 255, 255, 25))
        .visible(() -> shapeMode.get().sides())
        .build());

    private final Setting<SettingColor> lineColor = sgGeneral.add(new ColorSetting.Builder()
        .name("line-color")
        .defaultValue(new SettingColor(255, 255, 255, 255))
        .visible(() -> shapeMode.get().lines())
        .build());

    private final Setting<Boolean> syncColors = com.sacdj.reachthrough.SelectionColorSync.entitySetting(sgGeneral);

    private final Setting<Double> thickness = sgGeneral.add(new DoubleSetting.Builder()
        .name("line-thickness")
        .description("Outline thickness in blocks (0.0625 = one texture pixel). 0 = the normal thin 1-pixel lines.")
        .defaultValue(0)
        .min(0)
        .sliderRange(0, 0.15)
        .decimalPlaces(3)
        .visible(() -> shapeMode.get().lines())
        .build());

    private final Setting<Double> expand = sgGeneral.add(new DoubleSetting.Builder()
        .name("expand")
        .description("Grow the box this many blocks on every side (0 = exactly the hitbox).")
        .defaultValue(0)
        .range(-0.2, 1)
        .sliderRange(0, 0.5)
        .decimalPlaces(2)
        .build());

    private final Setting<Boolean> skipInvisible = sgGeneral.add(new BoolSetting.Builder()
        .name("skip-invisible")
        .description("Don't draw a box around invisible entities (e.g. invisible armor stands used as holograms).")
        .defaultValue(false)
        .build());

    public EntitySelection() {
        super(ReachThroughAddon.CATEGORY, "entity-selection", "Like Block Selection, for the entity under your crosshair (with line thickness).");
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (mc.level == null || !(mc.hitResult instanceof EntityHitResult hit)) return;
        Entity e = hit.getEntity();
        if (e == null || e.isRemoved() || (skipInvisible.get() && e.isInvisible())) return;
        // the hitbox where the entity is drawn this frame (between last tick and this one)
        Vec3 now = e.position(), drawn = e.getPosition(event.tickDelta);
        AABB b = e.getBoundingBox().move(drawn.x - now.x, drawn.y - now.y, drawn.z - now.z).inflate(expand.get());
        ThickBox.box(event.renderer, b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ,
            sideColor.get(), lineColor.get(), shapeMode.get(), thickness.get());
    }
}
