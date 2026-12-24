package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.Notices;
import com.sacdj.reachthrough.ReachThroughAddon;
import com.sacdj.reachthrough.ServerInfo;
import meteordevelopment.discordipc.DiscordIPC;
import meteordevelopment.discordipc.RichPresence;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.StringListSetting;
import meteordevelopment.meteorclient.settings.StringSetting;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.misc.DiscordPresence;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Discord rich presence that knows about Mining Masters: shows the game, what you're doing, inventory worth and museum
 * progress while you're on the plot, and something plainer elsewhere. Uses Asteroid's bundled Discord IPC library.
 */
@Works(Works.Where.MiningMasters)
@PlotSwitch(PlotSwitch.Mode.Off)
public class DiscordRpc extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgGame = settings.createGroup("Mining Masters");
    private final SettingGroup sgElse = settings.createGroup("Elsewhere");
    private final SettingGroup sgImages = settings.createGroup("Images");

    public enum Elsewhere { Hide, DiamondFire, Minecraft }

    // ---- General ----
    private final Setting<String> appId = sgGeneral.add(new StringSetting.Builder()
        .name("application-id")
        .description("Discord application the presence belongs to: its name shows after \"Playing\" and its icon in voice channels. Default is the Mining Masters app (Discord's own Minecraft app is 1402418491272986635).")
        .defaultValue("1581781618891296810")
        .onChanged(v -> reconnect())
        .build()
    );

    private final Setting<Integer> rotateSeconds = sgGeneral.add(new IntSetting.Builder()
        .name("rotate-seconds")
        .description("When there are several state lines, how long each one shows.")
        .defaultValue(15)
        .range(5, 300)
        .sliderRange(5, 60)
        .build()
    );

    private final Setting<Integer> afkSeconds = sgGeneral.add(new IntSetting.Builder()
        .name("afk-seconds")
        .description("No movement or looking around for this long = {activity} says AFK. 0 = never.")
        .defaultValue(120)
        .range(0, 3600)
        .sliderRange(0, 600)
        .build()
    );

    // ---- Mining Masters ----
    private final Setting<String> nwMatch = sgGame.add(new StringSetting.Builder()
        .name("new-world-match")
        .description("Standing on the New World plot's spot always counts as New World; otherwise this regex is checked against the sidebar title and tab header/footer (not the server address: mmnw.diamondfire.games can /join the standard plot too).")
        .defaultValue("(?i)mining masters:? ?new world")
        .build()
    );

    private final Setting<String> nwName = sgGame.add(new StringSetting.Builder()
        .name("new-world-name")
        .description("Name {game} turns into on New World.")
        .defaultValue("Mining Masters: New World")
        .build()
    );

    private final Setting<String> classicMatch = sgGame.add(new StringSetting.Builder()
        .name("classic-match")
        .description("The standard (original) Mining Masters plot: any Mining Masters plot that isn't New World. Shown as classic-name.")
        .defaultValue("(?i)mining masters")
        .build()
    );

    private final Setting<String> classicName = sgGame.add(new StringSetting.Builder()
        .name("classic-name")
        .description("Name {game} turns into on the standard Mining Masters.")
        .defaultValue("Mining Masters")
        .build()
    );

    private final Setting<String> details = sgGame.add(new StringSetting.Builder()
        .name("details")
        .description("Top line. Placeholders: {game} {activity} {area} {value} {value-full} {museum} {museum-left} {players} {name} {server}")
        .defaultValue("{game}")
        .build()
    );

    private final Setting<List<String>> states = sgGame.add(new StringListSetting.Builder()
        .name("state-lines")
        .description("Second line - rotates through these. Same placeholders as details. Lines whose placeholders have no data yet are skipped.")
        .defaultValue(new ArrayList<>(List.of("{activity} · Inventory {value}", "Museum {museum} discovered")))
        .build()
    );

    private final Setting<String> largeText = sgGame.add(new StringSetting.Builder()
        .name("large-image-text")
        .description("Hover text of the big image.")
        .defaultValue("{game} · by Synfall on DiamondFire")
        .build()
    );

    private final Setting<Boolean> useArea = sgGame.add(new BoolSetting.Builder()
        .name("use-mine-area")
        .description("When you're inside a named Mine Area box, {activity} says e.g. \"Mining in Copper Cave\" / \"In Copper Cave\", and {area} is its name.")
        .defaultValue(true)
        .build()
    );

    private final Setting<String> defaultArea = sgGame.add(new StringSetting.Builder()
        .name("default-area-name")
        .description("What {area} says when you're in no Mine Area box or RPC zone. Empty = lines using {area} are skipped.")
        .defaultValue("")
        .build()
    );

    private final Setting<List<String>> menus = sgGame.add(new StringListSetting.Builder()
        .name("menu-activities")
        .description("What {activity} says in a menu: \"title regex => text\", first match wins. Unmatched menus say \"In a menu\".")
        .defaultValue(new ArrayList<>(List.of(
            "(?i)collection|museum => Browsing the museum",
            "(?i)processor => Processing ores",
            "(?i)upgrade => Upgrading gear",
            "(?i)sell|hoarder => Selling items",
            "(?i)shop|store|buy|merchant|trader => Shopping",
            "(?i)craft|forge|smith|anvil|workbench => Crafting",
            "(?i)bank|vault|storage|chest => In storage",
            "(?i)quest|task|mission => Checking quests",
            "(?i)skill|stats|profile => Checking stats"
        )))
        .build()
    );

    public enum JoinMode { Off, AskToJoin, LinkButton, Alternate }

    private final Setting<JoinMode> joinMode = sgGame.add(new EnumSetting.Builder<JoinMode>()
        .name("join-button")
        .description("While you're on Mining Masters. AskToJoin: Discord's Ask to Join, which connects friends who run this mod to the plot. LinkButton: a button linking to the public build, for people without the mod. Discord refuses both at once (\"secrets cannot currently be sent with buttons\"), so Alternate switches between them every rotate-seconds.")
        .defaultValue(JoinMode.LinkButton)
        .onChanged(v -> lastJson = "")
        .build()
    );

    private final Setting<String> linkLabel = sgGame.add(new StringSetting.Builder()
        .name("link-label")
        .description("Text on the link button (max 32 characters).")
        .defaultValue("Get Mining Master")
        .visible(() -> joinMode.get() != JoinMode.Off && joinMode.get() != JoinMode.AskToJoin)
        .build()
    );

    private final Setting<String> linkUrl = sgGame.add(new StringSetting.Builder()
        .name("link-url")
        .description("Where the link button goes: the public build (its page says Asteroid is needed and links to it).")
        .defaultValue("https://github.com/sacdj1/mining-master")
        .visible(() -> joinMode.get() != JoinMode.Off && joinMode.get() != JoinMode.AskToJoin)
        .build()
    );

    private final Setting<String> link2Label = sgGame.add(new StringSetting.Builder()
        .name("link-2-label")
        .description("Optional second link button (Discord allows 2). Leave the label or url empty for none.")
        .defaultValue("")
        .visible(() -> joinMode.get() != JoinMode.Off && joinMode.get() != JoinMode.AskToJoin)
        .build()
    );

    private final Setting<String> link2Url = sgGame.add(new StringSetting.Builder()
        .name("link-2-url")
        .defaultValue("")
        .visible(() -> joinMode.get() != JoinMode.Off && joinMode.get() != JoinMode.AskToJoin)
        .build()
    );

    private final Setting<Boolean> gameTimer = sgGame.add(new BoolSetting.Builder()
        .name("time-since-joining")
        .description("Elapsed timer counts from when you joined the game (otherwise from when Minecraft started).")
        .defaultValue(true)
        .build()
    );

    // ---- Elsewhere ----
    private final Setting<Elsewhere> elsewhere = sgElse.add(new EnumSetting.Builder<Elsewhere>()
        .name("when-not-in-game")
        .description("What to show when you're not on the Mining Masters plot. DiamondFire: elsewhere on DF it says so, anywhere else it shows plain Minecraft. Minecraft: plain Minecraft everywhere.")
        .defaultValue(Elsewhere.DiamondFire)
        .build()
    );

    private final Setting<String> elseAppId = sgElse.add(new StringSetting.Builder()
        .name("elsewhere-application-id")
        .description("Discord application used off the plot, so it says \"Playing Minecraft\" instead of Mining Masters. Default is Discord's Minecraft app. Empty = keep the Mining Masters app.")
        .defaultValue("1402418491272986635")
        .onChanged(v -> reconnect())
        .build()
    );

    private final Setting<String> elseDetails = sgElse.add(new StringSetting.Builder()
        .name("diamondfire-details")
        .defaultValue("On DiamondFire")
        .build()
    );

    private final Setting<String> elseState = sgElse.add(new StringSetting.Builder()
        .name("diamondfire-state")
        .defaultValue("{activity}")
        .build()
    );

    // ---- Images ----
    private final Setting<String> largeImage = sgImages.add(new StringSetting.Builder()
        .name("large-image")
        .description("Image URL (https://...) or an art asset key of the Discord app (default: the Mining Masters app's diamond + fire).")
        .defaultValue("mining-masters-icon")
        .build()
    );

    private final Setting<String> elseImage = sgImages.add(new StringSetting.Builder()
        .name("elsewhere-image")
        .description("Big image off the plot: an image URL or an art asset key of the elsewhere app. Empty = your Minecraft head.")
        .defaultValue("")
        .build()
    );

    private final Setting<Boolean> headImage = sgImages.add(new BoolSetting.Builder()
        .name("your-head")
        .description("Small corner image = your Minecraft head (hover shows your name).")
        .defaultValue(true)
        .build()
    );

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("Mining Master");

    private final long startedAt = System.currentTimeMillis() / 1000;
    private long gameSince, lastAttempt, lastSend, lastActive = System.currentTimeMillis();
    private String lastGame, lastJson = "", connectedId = "";
    private String lastUnmatched = "";
    private int rotation;
    private long rotationAt;
    private long lastMining;
    private double lx, ly, lz;
    private float lyaw, lpitch;

    public DiscordRpc() {
        super(ReachThroughAddon.CATEGORY, "discord-rpc", "Discord status that shows Mining Masters: what you're doing, inventory worth, museum progress.");
    }

    @Override
    public void onActivate() {
        DiscordPresence other = Modules.get().get(DiscordPresence.class);
        if (other != null && other.isActive()) {
            other.toggle();
            Notices.info(this, "Turned off Asteroid's discord-presence (only one can talk to Discord).");
        }
        lastJson = "";
        lastAttempt = 0;
    }

    @Override
    public void onDeactivate() {
        DiscordIPC.stop();
    }

    private void reconnect() {
        if (!isActive()) return;
        DiscordIPC.stop();
        lastJson = "";
        lastAttempt = 0;
    }

    @EventHandler
    private void onTick(TickEvent.Post e) {
        long now = System.currentTimeMillis();
        trackActivity(now);

        // Off the plot it talks as another app (Minecraft), so switch apps when that changes.
        String wantId = wantedAppId();
        if (DiscordIPC.isConnected() && !wantId.equals(connectedId)) {
            DiscordIPC.stop();
            lastJson = "";
            lastAttempt = 0;
        }

        if (!DiscordIPC.isConnected()) {
            if (now - lastAttempt < 15_000) return;
            lastAttempt = now;
            long id;
            try { id = Long.parseLong(wantId); } catch (NumberFormatException ex) { return; }
            connectedId = wantId;
            DiscordIPC.setOnError((code, msg) -> {
                LOG.warn("Discord RPC error {}: {}", code, msg);
                mc.execute(() -> { if (isActive()) Notices.warn(this, "Discord said: %s (%s)", msg, code); });
            });
            boolean ok = DiscordIPC.start(id, () -> { lastJson = ""; LOG.info("Discord RPC ready (app {})", id); });
            if (!ok) LOG.info("Discord RPC: couldn't reach Discord, retrying in 15s");
            return;
        }
        if (now - lastSend < 5_000) return; // Discord allows ~5 updates / 20 s

        RichPresence p = build(now);
        if (p == null) return;
        String json = p.toJson().toString();
        if (json.equals(lastJson) && now - lastSend < 60_000) return; // re-send once a minute anyway
        DiscordIPC.setActivity(p);
        if (!json.equals(lastJson)) LOG.info("Discord RPC activity: {}", json);
        lastJson = json;
        lastSend = now;
    }

    private void trackActivity(long now) {
        if (mc.player == null) return;
        if (mc.gameMode != null && mc.gameMode.isDestroying()) lastMining = now;
        double x = mc.player.getX(), y = mc.player.getY(), z = mc.player.getZ();
        float yaw = mc.player.getYRot(), pitch = mc.player.getXRot();
        if (Math.abs(x - lx) + Math.abs(y - ly) + Math.abs(z - lz) > 0.05 || Math.abs(yaw - lyaw) + Math.abs(pitch - lpitch) > 1 || mc.gui.screen() != null) lastActive = now;
        lx = x; ly = y; lz = z; lyaw = yaw; lpitch = pitch;
    }

    private String wantedAppId() {
        String main = appId.get().trim();
        if (ServerInfo.onPlot()) return main;
        String other = elseAppId.get().trim();
        return other.isEmpty() ? main : other;
    }

    private RichPresence build(long now) {
        String ctx = context();
        String game = null;
        boolean newWorld = false;
        if (ServerInfo.onPlot()) {
            String shown = ctx.substring(ctx.indexOf('\n') + 1); // sidebar + tab list, without the address
            newWorld = ServerInfo.onNewWorld() || find(nwMatch.get(), shown);
            game = newWorld ? nwName.get() : classicName.get();
        }

        if (game == null ? lastGame != null : !game.equals(lastGame)) gameSince = now / 1000;
        lastGame = game;

        RichPresence p = new RichPresence();
        if (game != null) {
            String addr = mc.getCurrentServer() != null ? mc.getCurrentServer().ip : null;
            // Ask to Join connects to this address, which lands on New World: only offer it there.
            boolean canJoin = newWorld && com.sacdj.reachthrough.DiscordJoin.allowed(addr) && mc.player != null;
            String url = linkUrl.get().trim();
            String[] links = { linkLabel.get(), url, link2Label.get(), link2Url.get() };
            boolean canLink = !com.sacdj.reachthrough.DiscordJoin.buttons(links).isEmpty();
            boolean join = switch (joinMode.get()) {
                case AskToJoin -> canJoin;
                case Alternate -> canJoin && (!canLink || Math.floorMod(now / (rotateSeconds.get() * 1000L), 2) == 0);
                default -> false;
            };
            boolean link = !join && canLink && (joinMode.get() == JoinMode.LinkButton || joinMode.get() == JoinMode.Alternate);
            if (join) p = new com.sacdj.reachthrough.DiscordJoin.Presence("mm-" + mc.player.getUUID(), addr.trim().toLowerCase(java.util.Locale.ROOT),
                mc.getConnection() != null ? mc.getConnection().getOnlinePlayers().size() : 1, 100);
            else if (link) p = new com.sacdj.reachthrough.DiscordJoin.LinkPresence(links);
        }
        if (game != null) {
            p.setDetails(fill(details.get(), game));
            List<String> lines = new ArrayList<>();
            for (String s : states.get()) {
                String f = fill(s, game);
                if (f != null && !f.isBlank()) lines.add(f);
            }
            if (lines.isEmpty()) lines.add(activity()); // nothing to show yet (empty inventory, museum not indexed)
            if (!lines.isEmpty()) {
                if (now - rotationAt >= rotateSeconds.get() * 1000L) { rotation++; rotationAt = now; }
                p.setState(lines.get(Math.floorMod(rotation, lines.size())));
            }
            p.setLargeImage(largeImage.get(), orEmpty(fill(largeText.get(), game)));
            p.setStart(gameTimer.get() ? gameSince : startedAt);
        } else {
            boolean df = ServerInfo.onDiamondFire();
            Elsewhere mode = elsewhere.get();
            if (mode == Elsewhere.Hide) {
                // An empty presence clears it.
                return new RichPresence();
            }
            if (mode == Elsewhere.DiamondFire && df) {
                p.setDetails(orEmpty(fill(elseDetails.get(), "DiamondFire")));
                String st = fill(elseState.get(), "DiamondFire");
                if (st != null && !st.isBlank()) p.setState(st);
            } else {
                p.setDetails(mc.level == null ? "In the menus" : mc.getCurrentServer() != null ? "Multiplayer" : "Singleplayer");
            }
            String img = elseImage.get().trim();
            if (!img.isEmpty()) p.setLargeImage(img, df ? "DiamondFire" : "Minecraft");
            else if (mc.player != null) {
                String name = mc.player.getName().getString();
                p.setLargeImage("https://mc-heads.net/avatar/" + name + "/128", name);
            }
            p.setStart(startedAt);
            return p;
        }
        if (headImage.get() && mc.player != null) {
            String name = mc.player.getName().getString();
            p.setSmallImage("https://mc-heads.net/avatar/" + name + "/64", name);
        }
        return p;
    }

    /** Fills placeholders; returns null if one of them had no data (so that line gets skipped). */
    private String fill(String fmt, String game) {
        String s = fmt.replace("{game}", game);
        if (s.contains("{activity}")) s = s.replace("{activity}", activity());
        if (s.contains("{area}")) {
            String a = area();
            if (a == null && !defaultArea.get().isBlank()) a = defaultArea.get();
            if (a == null) return null;
            s = s.replace("{area}", a);
        }
        if (s.contains("{name}")) s = s.replace("{name}", mc.player != null ? mc.player.getName().getString() : "");
        if (s.contains("{server}")) s = s.replace("{server}", mc.getCurrentServer() != null ? mc.getCurrentServer().ip : "");
        if (s.contains("{players}")) {
            if (mc.getConnection() == null) return null;
            s = s.replace("{players}", String.valueOf(mc.getConnection().getOnlinePlayers().size()));
        }
        ItemInfo info = Modules.get().get(ItemInfo.class);
        if (s.contains("{value}") || s.contains("{value-full}")) {
            if (info == null || mc.player == null) return null;
            double v = info.totals(true, true)[0];
            if (v <= 0) return null;
            s = s.replace("{value-full}", ItemInfo.money(v)).replace("{value}", ItemInfo.shortMoney(v));
        }
        if (s.contains("{museum}") || s.contains("{museum-left}")) {
            if (info == null) return null;
            int[] c = info.museumCounts();
            if (c[0] + c[1] == 0) return null;
            s = s.replace("{museum}", c[0] + "/" + (c[0] + c[1])).replace("{museum-left}", String.valueOf(c[1]));
        }
        return s.length() > 128 ? s.substring(0, 127) + "…" : s;
    }

    private String activity() {
        long now = System.currentTimeMillis();
        if (mc.player == null) return "Loading";
        if (mc.gui.screen() instanceof AbstractContainerScreen<?> scr) {
            if (scr instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen) return "In inventory";
            String t = scr.getTitle().getString();
            for (String line : menus.get()) {
                int i = line.indexOf("=>");
                if (i < 0) continue;
                if (find(line.substring(0, i).trim(), t)) return line.substring(i + 2).trim();
            }
            if (!t.equals(lastUnmatched)) { lastUnmatched = t; LOG.info("Discord RPC: menu with no activity: \"{}\"", t.strip()); }
            return "In a menu";
        }
        String a = area();
        if (now - lastMining < 5_000) return a != null ? "Mining in " + a : "Mining";
        if (afkSeconds.get() > 0 && now - lastActive > afkSeconds.get() * 1000L) return a != null ? "AFK in " + a : "AFK";
        return a != null ? "In " + a : "Exploring";
    }

    /** Named Mine Area box you're standing in (or on top of), or null. */
    private String area() {
        if (!useArea.get() || mc.player == null) return null;
        net.minecraft.core.BlockPos feet = mc.player.blockPosition();
        String a = MineArea.boxNameAt(feet);
        if (a == null) a = MineArea.boxNameAt(feet.below());
        if (a == null && mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult b && b.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK) a = MineArea.boxNameAt(b.getBlockPos());
        return a;
    }

    private String context() {
        StringBuilder sb = new StringBuilder();
        if (mc.getCurrentServer() != null) sb.append(mc.getCurrentServer().ip.trim()).append('\n');
        if (mc.level != null) {
            Objective obj = mc.level.getScoreboard().getDisplayObjective(DisplaySlot.SIDEBAR);
            if (obj != null) sb.append(obj.getDisplayName().getString()).append('\n');
        }
        sb.append(ServerInfo.tabHeader).append('\n').append(ServerInfo.tabFooter);
        return sb.toString();
    }

    private static boolean find(String regex, String text) {
        if (regex == null || regex.isBlank()) return false;
        try {
            return Pattern.compile(regex, Pattern.MULTILINE).matcher(text).find();
        } catch (Exception e) {
            return false;
        }
    }

    private static String orEmpty(String s) { return s == null ? "" : s; }
}
