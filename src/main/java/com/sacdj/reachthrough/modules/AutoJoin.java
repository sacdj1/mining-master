package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.ReachThroughAddon;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.StringListSetting;
import meteordevelopment.meteorclient.settings.StringSetting;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import java.util.List;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;

/**
 * Joins a server automatically when the game starts. Only fires once per launch, and only if this
 * module was already on when the game opened (turn it on, then it takes effect next launch).
 */
@Works(Works.Where.MiningMasters)
@PlotSwitch(PlotSwitch.Mode.None)
public class AutoJoin extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<String> address = sgGeneral.add(new StringSetting.Builder()
        .name("server-address")
        .description("The server to join when the game opens, e.g. mcdiamondfire.com or play.example.net:25566.")
        .defaultValue("mmnw.diamondfire.games")
        .build()
    );

    private final Setting<Integer> delay = sgGeneral.add(new IntSetting.Builder()
        .name("delay")
        .description("Ticks to wait on the title screen before joining (20 = 1 second).")
        .defaultValue(20)
        .range(0, 400)
        .sliderRange(0, 100)
        .build()
    );

    private final Setting<Boolean> acceptPacks = sgGeneral.add(new BoolSetting.Builder()
        .name("auto-accept-resource-packs")
        .description("Accept server resource pack prompts automatically, on any server. Works even while Auto Join itself is off. The server is saved as 'packs: enabled'.")
        .defaultValue(true)
        .build()
    );

    private final Setting<List<String>> joinCommands = sgGeneral.add(new StringListSetting.Builder()
        .name("join-commands")
        .description("Commands/messages to send after the auto-join gets you in, in order, e.g. \"/join 12345\" or \"/plot 12345\".")
        .defaultValue(List.of("@s", "/c l"))
        .build()
    );

    private final Setting<Integer> commandDelay = sgGeneral.add(new IntSetting.Builder()
        .name("command-delay")
        .description("Ticks to wait after joining before the first command, and between commands (20 = 1 second).")
        .defaultValue(40)
        .range(0, 400)
        .sliderRange(0, 100)
        .build()
    );

    private final Setting<Boolean> commandsEveryJoin = sgGeneral.add(new BoolSetting.Builder()
        .name("commands-on-every-join")
        .description("Also send the join commands when you join the server-address server yourself (not just after the auto-join at launch). Never on other servers or singleplayer; for commands when joining a DF plot, use On Join.")
        .defaultValue(true)
        .build()
    );

    private static boolean done;
    private static boolean autoJoined;
    private static int commandIndex = -1;
    private static int commandTimer;

    /** Called by the always-on listener when you join a world. */
    public static void onJoined() {
        Modules modules = Modules.get();
        AutoJoin aj = modules == null ? null : modules.get(AutoJoin.class);
        if (aj == null || !aj.isActive()) return;
        if (!autoJoined && !aj.commandsEveryJoin.get()) return;
        autoJoined = false;
        if (aj.joinCommands.get().isEmpty()) return;
        if (!aj.onTargetServer()) return; // never on other servers or singleplayer
        commandIndex = 0;
        commandTimer = aj.commandDelay.get();
    }

    /** True when connected to the server in server-address (host compared case-insensitively, default port 25565). */
    private boolean onTargetServer() {
        Minecraft mc = Minecraft.getInstance();
        ServerData current = mc.getCurrentServer();
        if (current == null || mc.isLocalServer()) return false;
        String want = address.get().trim();
        if (!ServerAddress.isValidAddress(want) || !ServerAddress.isValidAddress(current.ip)) return false;
        ServerAddress a = ServerAddress.parseString(want), b = ServerAddress.parseString(current.ip);
        return host(a.getHost()).equals(host(b.getHost())) && a.getPort() == b.getPort();
    }

    private static String host(String h) {
        h = h.toLowerCase(java.util.Locale.ROOT);
        return h.endsWith(".") ? h.substring(0, h.length() - 1) : h;
    }

    private static void commandTick(Minecraft mc) {
        if (commandIndex < 0 || mc.player == null || mc.getConnection() == null) return;
        Modules modules = Modules.get();
        AutoJoin aj = modules == null ? null : modules.get(AutoJoin.class);
        if (aj == null || !aj.onTargetServer()) { commandIndex = -1; return; }
        if (commandTimer-- > 0) return;
        List<String> cmds = aj.joinCommands.get();
        if (commandIndex >= cmds.size()) { commandIndex = -1; return; }
        String cmd = cmds.get(commandIndex++).trim();
        if (!cmd.isEmpty()) ChatUtils.sendPlayerMsg(cmd);
        commandTimer = aj.commandDelay.get();
    }

    /** True if server resource pack prompts should be accepted automatically. */
    public static boolean autoAcceptPacks() {
        Modules modules = Modules.get();
        AutoJoin aj = modules == null ? null : modules.get(AutoJoin.class);
        return aj != null && aj.acceptPacks.get(); // on its own: doesn't need Auto Join to be on
    }
    private static int waited;

    /** True only the first time it's asked on this install (leaves a marker in mining-master/). */
    private static boolean firstLaunch() {
        java.nio.file.Path marker = net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().resolve("mining-master").resolve("auto-join-default-on");
        if (java.nio.file.Files.exists(marker)) return false;
        try {
            java.nio.file.Files.createDirectories(marker.getParent());
            java.nio.file.Files.writeString(marker, "Auto Join was turned on once by default. Delete this file to have it turned on again next launch.\n");
        } catch (java.io.IOException e) {
            return false; // can't remember it: don't keep forcing it on
        }
        return true;
    }

    public AutoJoin() {
        super(ReachThroughAddon.CATEGORY, "auto-join",
            "Joins a server when the game opens (if this was on beforehand). Only once per launch.");
    }

    /** Called every tick by the always-on listener (works even before any world is loaded). */
    public static void tick(Minecraft mc) {
        commandTick(mc);
        if (done) return;
        if (!(mc.gui.screen() instanceof TitleScreen title)) return;
        Modules modules = Modules.get();
        AutoJoin aj = modules == null ? null : modules.get(AutoJoin.class);
        if (aj != null && !aj.isActive() && firstLaunch()) aj.toggle(); // on by default: once, on the first launch with it
        if (aj == null || !aj.isActive()) {
            done = true; // was off when the game opened: do nothing this launch
            return;
        }
        if (waited++ < aj.delay.get()) return;
        done = true;
        String addr = aj.address.get().trim();
        if (!ServerAddress.isValidAddress(addr)) {
            aj.warning("Invalid server address: %s", addr);
            return;
        }
        ServerData data = new ServerData(addr, addr, ServerData.Type.OTHER);
        if (aj.acceptPacks.get()) data.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED); // packs allowed from the start
        autoJoined = true;
        ConnectScreen.startConnecting(title, mc, ServerAddress.parseString(addr), data, false, null);
    }
}
