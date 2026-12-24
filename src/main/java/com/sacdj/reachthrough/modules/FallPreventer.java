package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.Notices;
import com.sacdj.reachthrough.ReachThroughAddon;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.KeybindSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.StringListSetting;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;

import java.util.ArrayList;
import java.util.List;

/**
 * Fall Preventer: refuses to break a block under you if removing it would drop you far enough to hurt or
 * kill you. Applies to every way of breaking (normal mining, Mine Area...), because it hooks
 * into the same check Layer Guard uses.
 *
 * The allowed drop can be set per server / per game: a rule matches text in the server address, the
 * sidebar (scoreboard) title, or the tab list header/footer.
 */
@Works(Works.Where.Anywhere)
@PlotSwitch(PlotSwitch.Mode.On)
public class FallPreventer extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgRules = settings.createGroup("Per Server / Game");

    public enum Check { Distance, Health }

    private final Setting<Check> check = sgGeneral.add(new EnumSetting.Builder<Check>()
        .name("check")
        .description("Health = work out the fall damage from your current health (and the server's fall attributes) and block it only if it would leave you with less than health-margin. Distance = block any drop longer than max-fall, whatever your health.")
        .defaultValue(Check.Health)
        .build()
    );

    private final Setting<Integer> maxFall = sgGeneral.add(new IntSetting.Builder()
        .name("max-fall")
        .description("Longest drop (in blocks) you may cause by mining under yourself. Vanilla: 3 or less never hurts, about 23 kills from full health.")
        .defaultValue(3)
        .range(0, 256)
        .sliderRange(0, 30)
        .build()
    );

    private final Setting<Double> healthMargin = sgGeneral.add(new DoubleSetting.Builder()
        .name("health-margin")
        .description("Health mode: the least health you may be left with after the fall (1 = half a heart, 2 = one heart).")
        .defaultValue(1)
        .range(0, 40)
        .sliderRange(0, 10)
        .visible(() -> check.get() == Check.Health)
        .build()
    );

    private final Setting<Boolean> learnDamage = sgGeneral.add(new BoolSetting.Builder()
        .name("learn-fall-damage")
        .description("Health mode: after each fall, compare the damage you really took with the vanilla damage and keep the ratio in fall-damage-factor (DiamondFire armour like Mining Boots lowers it). Lower readings bring it down slowly, higher ones at once.")
        .defaultValue(true)
        .visible(() -> check.get() == Check.Health)
        .build()
    );

    private final Setting<Double> damageFactor = sgGeneral.add(new DoubleSetting.Builder()
        .name("fall-damage-factor")
        .description("Health mode: the share of vanilla fall damage you really take (1 = all of it, 0.5 = half). Learned with learn-fall-damage, or set it yourself.")
        .defaultValue(1)
        .range(0.05, 2)
        .sliderRange(0.1, 1)
        .visible(() -> check.get() == Check.Health)
        .build()
    );

    private final Setting<Boolean> softLandings = sgGeneral.add(new BoolSetting.Builder()
        .name("soft-landings")
        .description("Landing in water, on slime, in cobwebs or powder snow counts as safe.")
        .defaultValue(true)
        .build()
    );

    public enum Output { Chat, ActionBar, Both, Silent }

    private final Setting<Output> output = sgGeneral.add(new EnumSetting.Builder<Output>()
        .name("output")
        .description("Where to say it when Fall Preventer stops a break: chat, the line above the hotbar, both, or nowhere.")
        .defaultValue(Output.Chat)
        .build()
    );

    private final SettingGroup sgHud = settings.createGroup("HUD");

    private final Setting<Boolean> hudOnlyWhenFired = sgHud.add(new BoolSetting.Builder()
        .name("hud-only-when-fired")
        .description("The fall-preventer-status HUD stays hidden and only pops up for a moment when Fall Preventer stops a break.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Double> hudFiredSeconds = sgHud.add(new DoubleSetting.Builder()
        .name("hud-fired-seconds")
        .description("How long the \"BLOCKED\" line (and the HUD, with hud-only-when-fired) stays after it fires.")
        .defaultValue(3)
        .range(0.5, 30)
        .sliderRange(1, 10)
        .build()
    );

    private final Setting<List<String>> rules = sgRules.add(new StringListSetting.Builder()
        .name("rules")
        .description("One rule per line: \"text = N\" (max fall N blocks) or \"text = off\" (no fall damage there, don't block). "
            + "The text is matched (ignoring case) against the server address, the sidebar title and the tab list header/footer. First match wins; no match = max-fall / check above.")
        .defaultValue(new ArrayList<>())
        .build()
    );

    private final Setting<Keybind> saveRule = sgRules.add(new KeybindSetting.Builder()
        .name("save-for-this-server")
        .description("Adds (or updates) a rule for the server you're on with the current max-fall.")
        .defaultValue(Keybind.none())
        .action(this::saveForServer)
        .build()
    );

    public FallPreventer() {
        super(ReachThroughAddon.CATEGORY, "fall-preventer",
            "Stops you mining a block under you when the drop could hurt or kill you. Distance can be set per server or game.");
    }

    // Rules

    /** Active rule value: null = no rule matched, -1 = "off", otherwise the max fall in blocks. */
    private Integer ruleValue() {
        if (rules.get().isEmpty()) return null;
        String haystack = context().toLowerCase();
        for (String line : rules.get()) {
            int eq = line.lastIndexOf('=');
            if (eq <= 0) continue;
            String key = line.substring(0, eq).trim().toLowerCase();
            String val = line.substring(eq + 1).trim().toLowerCase();
            if (key.isEmpty() || !haystack.contains(key)) continue;
            if (val.equals("off")) return -1;
            try {
                return Math.max(0, Integer.parseInt(val));
            } catch (NumberFormatException ignored) {
            }
        }
        return null;
    }

    private String context() {
        StringBuilder sb = new StringBuilder();
        if (mc.getCurrentServer() != null) sb.append(mc.getCurrentServer().ip).append('\n');
        if (mc.level != null) {
            Objective obj = mc.level.getScoreboard().getDisplayObjective(DisplaySlot.SIDEBAR);
            if (obj != null) sb.append(obj.getDisplayName().getString()).append('\n');
        }
        sb.append(com.sacdj.reachthrough.ServerInfo.tabHeader).append('\n').append(com.sacdj.reachthrough.ServerInfo.tabFooter);
        return sb.toString();
    }

    private void saveForServer() {
        if (mc.player == null || !com.sacdj.reachthrough.ActivationWatchdog.keysFree()) return;
        if (mc.getCurrentServer() == null) {
            Notices.warn(this, "Not on a server (singleplayer uses max-fall directly).");
            return;
        }
        String ip = mc.getCurrentServer().ip.trim();
        List<String> list = new ArrayList<>(rules.get());
        list.removeIf(l -> l.contains("=") && l.substring(0, l.lastIndexOf('=')).trim().equalsIgnoreCase(ip));
        list.add(ip + " = " + maxFall.get());
        rules.set(list);
        meteordevelopment.meteorclient.systems.Systems.save();
        Notices.info(this, "Saved: %s = %d", ip, maxFall.get());
    }

    // The check

    // ---- learning the real fall damage

    private float airFall, healthBefore;
    private boolean wasAir;
    private int landedTicks = -1;
    private double landedPredicted, landedFall;
    private float landedLow;

    @meteordevelopment.orbit.EventHandler
    private void onTick(meteordevelopment.meteorclient.events.world.TickEvent.Post event) {
        var p = mc.player;
        if (p == null || !learnDamage.get() || check.get() != Check.Health) { landedTicks = -1; return; }
        if (!p.onGround()) {
            if (!p.isInWater() && !p.isInLava() && !p.getAbilities().flying && !p.isFallFlying()) airFall = Math.max(airFall, (float) p.fallDistance);
            else airFall = 0;
            healthBefore = p.getHealth() + p.getAbsorptionAmount();
            wasAir = true;
            return;
        }
        if (wasAir) {
            wasAir = false;
            double safe = p.getAttributeValue(Attributes.SAFE_FALL_DISTANCE), mult = p.getAttributeValue(Attributes.FALL_DAMAGE_MULTIPLIER);
            double predicted = Math.ceil((airFall - safe) * mult);
            BlockState under = mc.level.getBlockState(p.blockPosition().below());
            boolean soft = p.isInWater() || under.is(Blocks.SLIME_BLOCK) || under.is(Blocks.HAY_BLOCK) || under.is(Blocks.HONEY_BLOCK) || p.isInPowderSnow;
            if (predicted >= 2 && !soft) { landedTicks = 0; landedPredicted = predicted; landedFall = airFall; landedLow = healthBefore; }
            airFall = 0;
        }
        if (landedTicks < 0) return;
        // the server's health update can take a few ticks: take the lowest health within half a second
        landedLow = Math.min(landedLow, p.getHealth() + p.getAbsorptionAmount());
        if (++landedTicks < 10) return;
        landedTicks = -1;
        double taken = healthBefore - landedLow;
        if (taken <= 0 || p.isDeadOrDying() || landedLow <= 0) return; // no damage seen (or it killed you): learn nothing
        double sample = Math.min(2, taken / landedPredicted);
        double old = damageFactor.get();
        double next = sample >= old ? sample : old * 0.7 + sample * 0.3; // up at once, down slowly
        next = Math.max(0.05, Math.min(2, Math.round(next * 100) / 100.0));
        if (Math.abs(next - old) >= 0.02) {
            damageFactor.set(next);
            Notices.info(this, "Fall damage: a %.0f-block fall took %.1f hearts (vanilla %.1f), fall-damage-factor now %.2f.", landedFall, taken / 2, landedPredicted / 2, next);
        }
    }

    /** True if Fall Preventer is on and breaking this block could make you fall too far. */
    public static boolean blocks(BlockPos pos) {
        return blocks(pos, false);
    }

    /** Same, and with warn = true shows the "not breaking that" message (used when a real break is stopped). */
    public static boolean blocks(BlockPos pos, boolean warn) {
        Modules modules = Modules.get();
        if (modules == null) return false;
        FallPreventer fp = modules.get(FallPreventer.class);
        return fp != null && fp.isActive() && fp.dangerous(pos, warn);
    }

    private long lastWarn, lastFired;
    private BlockPos lastWarnPos;
    private double lastFall;

    /** Drop you'd take if this block were gone: NaN if it isn't under you, 0 for a soft landing, +inf for the void. */
    private double fallIfRemoved(BlockPos pos) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return Double.NaN;
        AABB bb = mc.player.getBoundingBox();
        // Only blocks below your feet and under your hitbox can drop you.
        if (pos.getY() >= Math.floor(bb.minY + 1e-3)) return Double.NaN;
        int x1 = (int) Math.floor(bb.minX + 1e-3), x2 = (int) Math.floor(bb.maxX - 1e-3);
        int z1 = (int) Math.floor(bb.minZ + 1e-3), z2 = (int) Math.floor(bb.maxZ - 1e-3);
        if (pos.getX() < x1 || pos.getX() > x2 || pos.getZ() < z1 || pos.getZ() > z2) return Double.NaN;

        // Where would you land with that block gone? The highest support under any part of your hitbox.
        double land = Double.NEGATIVE_INFINITY;
        boolean soft = false;
        int bottom = mc.level.getMinY();
        for (int x = x1; x <= x2; x++) {
            for (int z = z1; z <= z2; z++) {
                for (int y = (int) Math.floor(bb.minY - 1e-3); y >= bottom && y >= bb.minY - 300; y--) {
                    BlockPos p = new BlockPos(x, y, z);
                    if (p.equals(pos)) continue;
                    BlockState st = mc.level.getBlockState(p);
                    if (softLandings.get() && isSoft(st)) {
                        if (y + 1 > land) { land = y + 1; soft = true; }
                        break;
                    }
                    VoxelShape shape = st.getCollisionShape(mc.level, p);
                    if (!shape.isEmpty()) {
                        double top = y + shape.max(net.minecraft.core.Direction.Axis.Y);
                        if (top <= bb.minY + 1e-3) {
                            if (top > land) { land = top; soft = false; }
                            break;
                        }
                    }
                }
            }
        }
        if (soft) return 0;
        return land == Double.NEGATIVE_INFINITY ? Double.POSITIVE_INFINITY : Math.max(0, bb.minY - land);
    }

    /** Would a drop this long be too much right now (rule, distance or health check)? */
    private boolean tooFar(double fall) {
        if (Double.isNaN(fall) || fall <= 0) return false;
        Integer rule = ruleValue();
        if (rule != null) return rule >= 0 && fall > rule + 1e-3;
        if (check.get() == Check.Distance) return fall > maxFall.get() + 1e-3;
        double safe = mc.player.getAttributeValue(Attributes.SAFE_FALL_DISTANCE);
        double mult = mc.player.getAttributeValue(Attributes.FALL_DAMAGE_MULTIPLIER);
        double damage = Math.ceil((fall - safe) * mult * damageFactor.get());
        double left = mc.player.getHealth() + mc.player.getAbsorptionAmount() - damage;
        return damage > 0 && left < Math.max(healthMargin.get(), 0.01); // never a fall that leaves 0

    }

    private boolean dangerous(BlockPos pos, boolean warn) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return false;
        if (mc.player.getAbilities().invulnerable || mc.player.getAbilities().flying) return false;
        double fall = fallIfRemoved(pos);
        boolean danger = tooFar(fall);
        if (danger && warn) fired(pos, fall);
        return danger;
    }

    /** It stopped a break: remember it for the HUD and say so (once per block, at most every 2 seconds). */
    private void fired(BlockPos pos, double fall) {
        long now = System.currentTimeMillis();
        lastFired = now;
        lastFall = fall;
        if (output.get() == Output.Silent) return;
        if (now - lastWarn < 2000 || (pos.equals(lastWarnPos) && now - lastWarn < 6000)) return;
        lastWarn = now;
        lastWarnPos = pos.immutable();
        String d = fall == Double.POSITIVE_INFINITY ? "into the void" : String.format("%.0f blocks", fall);
        String msg = "Not breaking that block, you'd fall " + d + ".";
        if (output.get() == Output.Chat || output.get() == Output.Both) Notices.info(this, msg);
        if (output.get() == Output.ActionBar || output.get() == Output.Both && !Notices.hudOn()) Notices.overlay(this, msg);
    }

    // HUD

    public java.util.List<com.sacdj.reachthrough.hud.StatusHud.Line> hudLines() {
        java.util.List<com.sacdj.reachthrough.hud.StatusHud.Line> out = new ArrayList<>();
        boolean recent = System.currentTimeMillis() - lastFired < hudFiredSeconds.get() * 1000;
        if (hudOnlyWhenFired.get() && !recent) return out;
        if (!isActive()) {
            out.add(new com.sacdj.reachthrough.hud.StatusHud.Line("Fall Preventer: off", com.sacdj.reachthrough.hud.StatusHud.OFF));
            return out;
        }
        out.add(new com.sacdj.reachthrough.hud.StatusHud.Line("Fall Preventer: " + getInfoString(), com.sacdj.reachthrough.hud.StatusHud.ON));
        if (mc.player != null && mc.level != null) {
            double fall = fallIfRemoved(BlockPos.containing(mc.player.getX(), mc.player.getBoundingBox().minY - 0.5, mc.player.getZ()));
            if (!Double.isNaN(fall)) {
                String d = fall == Double.POSITIVE_INFINITY ? "void" : String.format("%.0f", fall);
                out.add(new com.sacdj.reachthrough.hud.StatusHud.Line("Drop if block below goes: " + d,
                    tooFar(fall) ? com.sacdj.reachthrough.hud.StatusHud.BAD : com.sacdj.reachthrough.hud.StatusHud.INFO));
            }
        }
        if (recent) {
            String d = lastFall == Double.POSITIVE_INFINITY ? "into the void" : String.format("%.0f blocks", lastFall);
            out.add(new com.sacdj.reachthrough.hud.StatusHud.Line("BLOCKED: would fall " + d, com.sacdj.reachthrough.hud.StatusHud.BAD));
        }
        return out;
    }

    private static boolean isSoft(BlockState st) {
        return st.getFluidState().is(Fluids.WATER) || st.getFluidState().is(Fluids.FLOWING_WATER)
            || st.is(Blocks.SLIME_BLOCK) || st.is(Blocks.COBWEB) || st.is(Blocks.POWDER_SNOW);
    }

    @Override
    public String getInfoString() {
        Integer rule = mc.player == null ? null : ruleValue();
        if (rule != null) return rule < 0 ? "off here" : "max " + rule + " (rule)";
        return check.get() == Check.Health ? "health check" : "max " + maxFall.get();
    }
}
