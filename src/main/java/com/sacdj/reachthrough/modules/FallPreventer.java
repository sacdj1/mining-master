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
        .description("Health mode: after each fall of 2+ blocks, note the damage you really took: per distance for the Learned model (mining-master/fall-damage.txt), and as the ratio to vanilla damage in fall-damage-factor (DiamondFire armour like Mining Boots lowers it; lower readings bring it down slowly, higher ones at once).")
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

    public enum Model { Learned, Factor, Vanilla }

    private final Setting<Model> model = sgGeneral.add(new EnumSetting.Builder<Model>()
        .name("damage-model")
        .description("Health mode, how fall damage is worked out. Learned = from the falls you really took, kept per distance (mining-master/fall-damage.txt): "
            + "between falls it has seen it goes by them, past the longest one it continues their slope, so any custom server formula is followed. "
            + "Until it has seen a fall it uses Factor. Factor = vanilla damage x fall-damage-factor. Vanilla = the vanilla formula only.")
        .defaultValue(Model.Learned)
        .visible(() -> check.get() == Check.Health)
        .build()
    );

    private final Setting<Integer> safetyPercent = sgGeneral.add(new IntSetting.Builder()
        .name("safety-margin-percent")
        .description("Health mode: add this much to the predicted fall damage, to be safe (0 = trust the prediction).")
        .defaultValue(10)
        .range(0, 200)
        .sliderRange(0, 50)
        .visible(() -> check.get() == Check.Health)
        .build()
    );

    private final Setting<Boolean> scaleMaxHealth = sgGeneral.add(new BoolSetting.Builder()
        .name("scale-with-max-health")
        .description("Learned model: the server deals fall damage as a share of your max health, so a learned fall is scaled to your max health now (turn on if your max health changes and the predictions are off).")
        .defaultValue(false)
        .visible(() -> check.get() == Check.Health && model.get() == Model.Learned)
        .build()
    );

    private final Setting<Keybind> forget = sgGeneral.add(new KeybindSetting.Builder()
        .name("forget-learned-falls")
        .description("Clears the learned falls (mining-master/fall-damage.txt), e.g. after changing boots.")
        .defaultValue(Keybind.none())
        .action(this::forgetFalls)
        .visible(() -> check.get() == Check.Health && model.get() == Model.Learned)
        .build()
    );

    private final Setting<List<String>> noFallGear = sgGeneral.add(new StringListSetting.Builder()
        .name("no-fall-damage-gear")
        .description("Gear that stops all fall damage: part of its name (spaces and case don't matter) or its hypercube id. While you wear one of these (armour slots or offhand), Fall Preventer never blocks a break for falling, and learn-fall-damage doesn't learn from those falls.")
        .defaultValue(new ArrayList<>(List.of("Aeroboots")))
        .build()
    );

    /** A gear entry matches when its name is part of the item's name, spaces and case ignored ("Aero Boots" = Netherite Aeroboots), or it's the id. */
    static boolean gearMatch(String name, String id, String entry) {
        String n = name.replace(" ", "").toLowerCase(java.util.Locale.ROOT), e = entry.replace(" ", "").toLowerCase(java.util.Locale.ROOT);
        return !e.isEmpty() && (n.contains(e) || (!id.isEmpty() && id.equalsIgnoreCase(entry.trim().replace(' ', '_'))));
    }

    /** Wearing gear from no-fall-damage-gear? */
    private boolean noFallDamage() {
        if (mc.player == null || noFallGear.get().isEmpty()) return false;
        var inv = mc.player.getInventory();
        for (int i = 36; i < Math.min(41, inv.getContainerSize()); i++) {
            var st = inv.getItem(i);
            if (st.isEmpty()) continue;
            String name = st.getHoverName().getString().replaceAll("\\p{Cf}", "").trim();
            String id = com.sacdj.reachthrough.ItemIds.id(st);
            for (String g : noFallGear.get()) {
                String k = g.trim();
                if (k.isEmpty()) continue;
                if (gearMatch(name, id, k)) return true;
            }
        }
        return false;
    }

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
        if (p == null || !learnDamage.get() || check.get() != Check.Health || noFallDamage()) { landedTicks = -1; wasAir = false; airFall = 0; return; }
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
            if ((predicted >= 2 || airFall >= MIN_SAMPLE) && !soft) { landedTicks = 0; landedPredicted = predicted; landedFall = airFall; landedLow = healthBefore; }
            airFall = 0;
        }
        if (landedTicks < 0) return;
        // the server's health update can take a few ticks: take the lowest health within half a second
        landedLow = Math.min(landedLow, p.getHealth() + p.getAbsorptionAmount());
        if (++landedTicks < 20) return; // a second: custom servers can deal it a little late
        landedTicks = -1;
        double taken = healthBefore - landedLow;
        boolean died = p.isDeadOrDying() || landedLow <= 0;
        if (landedFall >= MIN_SAMPLE) addSample(landedFall, died ? healthBefore : Math.max(0, taken), p.getMaxHealth(), died);
        if (taken <= 0 || died || landedPredicted < 2) return; // no damage seen (or it killed you): factor learns nothing
        double sample = Math.min(2, taken / landedPredicted);
        double old = damageFactor.get();
        double next = sample >= old ? sample : old * 0.7 + sample * 0.3; // up at once, down slowly
        next = Math.max(0.05, Math.min(2, Math.round(next * 100) / 100.0));
        if (Math.abs(next - old) >= 0.02) {
            damageFactor.set(next);
            if (model.get() != Model.Learned) Notices.info(this, "Fall damage: a %.0f-block fall took %.1f hearts (vanilla %.1f), fall-damage-factor now %.2f.", landedFall, taken / 2, landedPredicted / 2, next);
        }
    }

    // ---- learned falls: per half block of fall, the last few damages seen (health points), with your max health then

    private static final double MIN_SAMPLE = 2;
    private static final int KEEP = 5;
    private static final java.nio.file.Path FILE = net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir()
        .resolve("mining-master").resolve("fall-damage.txt");
    private final java.util.TreeMap<Integer, java.util.ArrayDeque<double[]>> samples = new java.util.TreeMap<>();
    private boolean loaded;

    private void load() {
        if (loaded) return;
        loaded = true;
        try {
            if (!java.nio.file.Files.exists(FILE)) return;
            for (String l : java.nio.file.Files.readAllLines(FILE)) {
                String[] a = l.trim().split("\\s+");
                if (a.length < 3 || l.startsWith("#")) continue;
                try {
                    put(Double.parseDouble(a[0]), Double.parseDouble(a[1]), Double.parseDouble(a[2]));
                } catch (NumberFormatException ignored) {
                }
            }
        } catch (Exception e) {
            org.slf4j.LoggerFactory.getLogger("Mining Master").warn("Fall Preventer: couldn't read {}: {}", FILE, e.toString());
        }
    }

    private void save() {
        List<String> out = new ArrayList<>();
        out.add("# fall-blocks damage-taken max-health (learned by Fall Preventer; delete to start over)");
        samples.forEach((b, q) -> q.forEach(s -> out.add(String.format(java.util.Locale.ROOT, "%.1f %.2f %.1f", b / 2.0, s[0], s[1]))));
        try {
            java.nio.file.Files.createDirectories(FILE.getParent());
            java.nio.file.Files.write(FILE, out);
        } catch (Exception e) {
            org.slf4j.LoggerFactory.getLogger("Mining Master").warn("Fall Preventer: couldn't save {}: {}", FILE, e.toString());
        }
    }

    private void put(double fall, double damage, double maxHealth) {
        var q = samples.computeIfAbsent((int) Math.round(fall * 2), k -> new java.util.ArrayDeque<>());
        q.addLast(new double[]{damage, maxHealth});
        while (q.size() > KEEP) q.removeFirst();
    }

    private void addSample(double fall, double damage, double maxHealth, boolean died) {
        load();
        double before = model.get() == Model.Learned && !samples.isEmpty() ? learned(fall) : Double.NaN;
        put(fall, damage, maxHealth);
        save();
        if (damage <= 0) return;
        String was = Double.isNaN(before) ? "" : String.format(", predicted %.1f", before / 2);
        org.slf4j.LoggerFactory.getLogger("Mining Master").info("Fall Preventer: learned a {}-block fall: {} damage (max health {}){}",
            String.format("%.1f", fall), String.format("%.1f", damage), maxHealth, died ? " - it killed you, so at least that" : "");
        // say it only when it's new or the prediction was more than half a heart off
        if (model.get() == Model.Learned && check.get() == Check.Health && (Double.isNaN(before) || Math.abs(before - damage) > 1))
            Notices.info(this, "Learned: a %.1f-block fall %s %.1f hearts%s.", fall, died ? "kills (at least" : "takes", damage / 2, (died ? ")" : "") + was);
    }

    private void forgetFalls() {
        if (!com.sacdj.reachthrough.ActivationWatchdog.keysFree()) return;
        load();
        samples.clear();
        save();
        Notices.info(this, "Forgot the learned falls.");
    }

    private double vanilla(double fall) {
        double safe = mc.player.getAttributeValue(Attributes.SAFE_FALL_DISTANCE);
        double mult = mc.player.getAttributeValue(Attributes.FALL_DAMAGE_MULTIPLIER);
        return Math.max(0, Math.ceil((fall - safe) * mult));
    }

    /** Predicted damage (health points) for a fall of this many blocks, safety margin included. */
    public double predictDamage(double fall) {
        double d = switch (model.get()) {
            case Vanilla -> vanilla(fall);
            case Factor -> Math.ceil(vanilla(fall) * damageFactor.get());
            case Learned -> {
                load();
                yield samples.isEmpty() ? Math.ceil(vanilla(fall) * damageFactor.get()) : learned(fall);
            }
        };
        return d <= 0 ? 0 : d * (1 + safetyPercent.get() / 100.0);
    }

    /**
     * From the learned falls: each distance takes the most damage seen there (scaled to your max health with
     * scale-with-max-health), made never to drop as the fall gets longer. Between two learned distances it's a
     * straight line; past the longest it goes on with the slope fitted through the falls that hurt (or the
     * vanilla slope x fall-damage-factor if fewer than two did); below the shortest it goes down that slope.
     */
    private double learned(double fall) {
        double maxNow = mc.player.getMaxHealth();
        int n = samples.size();
        double[] fx = new double[n], dy = new double[n];
        int i = 0;
        double env = 0;
        for (var e : samples.entrySet()) {
            double m = 0;
            for (double[] s : e.getValue()) m = Math.max(m, scaleMaxHealth.get() && s[1] > 0 ? s[0] * maxNow / s[1] : s[0]);
            env = Math.max(env, m);
            fx[i] = e.getKey() / 2.0;
            dy[i++] = env;
        }
        // slope through the falls that hurt
        double sx = 0, sy = 0, sxx = 0, sxy = 0;
        int k = 0;
        for (int j = 0; j < n; j++) {
            if (dy[j] <= 0) continue;
            sx += fx[j]; sy += dy[j]; sxx += fx[j] * fx[j]; sxy += fx[j] * dy[j]; k++;
        }
        double slope = k >= 2 && sxx * k - sx * sx > 1e-6 ? (k * sxy - sx * sy) / (k * sxx - sx * sx) : Double.NaN;
        double fallback = mc.player.getAttributeValue(Attributes.FALL_DAMAGE_MULTIPLIER) * damageFactor.get();
        if (Double.isNaN(slope) || slope <= 0) slope = fallback;
        if (fall >= fx[n - 1]) return dy[n - 1] + slope * (fall - fx[n - 1]);
        if (fall <= fx[0]) return dy[0] <= 0 ? 0 : Math.max(0, dy[0] - slope * (fx[0] - fall));
        for (int j = 1; j < n; j++) {
            if (fall <= fx[j]) {
                double t = (fall - fx[j - 1]) / (fx[j] - fx[j - 1]);
                return dy[j - 1] + (dy[j] - dy[j - 1]) * t;
            }
        }
        return dy[n - 1];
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
        if (fall != Double.POSITIVE_INFINITY && noFallDamage()) return false; // e.g. Aero Boots (the void still kills)
        Integer rule = ruleValue();
        if (rule != null) return rule >= 0 && fall > rule + 1e-3;
        if (check.get() == Check.Distance) return fall > maxFall.get() + 1e-3;
        if (fall == Double.POSITIVE_INFINITY) return true;
        double damage = predictDamage(fall);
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
                if (check.get() == Check.Health && fall > 0 && fall != Double.POSITIVE_INFINITY && ruleValue() == null)
                    d += String.format(" (~%.1f hearts)", predictDamage(fall) / 2);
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
        if (mc.player != null && noFallDamage()) return "no fall damage (gear)";
        Integer rule = mc.player == null ? null : ruleValue();
        if (rule != null) return rule < 0 ? "off here" : "max " + rule + " (rule)";
        return check.get() == Check.Health ? "health check" : "max " + maxFall.get();
    }
}
