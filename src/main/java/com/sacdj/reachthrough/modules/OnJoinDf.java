package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.Notices;
import com.sacdj.reachthrough.ReachThroughAddon;
import com.sacdj.reachthrough.ServerInfo;
import meteordevelopment.meteorclient.events.game.GameJoinedEvent;
import meteordevelopment.meteorclient.events.game.ReceiveMessageEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.StringListSetting;
import meteordevelopment.meteorclient.settings.StringSetting;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import meteordevelopment.orbit.EventHandler;

import java.util.ArrayDeque;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Sends commands when you join a plot on DiamondFire. A plot join is seen from DF's "Joined game: ..."
 * chat line, or (for Mining Masters) from the plot detection in {@link ServerInfo}. Never fires
 * anywhere but DiamondFire.
 */
@Works(Works.Where.DiamondFire)
@PlotSwitch(PlotSwitch.Mode.None)
public class OnJoinDf extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<List<String>> commands = sgGeneral.add(new StringListSetting.Builder()
        .name("commands")
        .description("Sent in order when you join a plot. A plain line runs on every plot; 'plot regex => command' only on plots whose name matches, e.g. 'mining masters => /c l'. "
            + "A command starting with the Asteroid prefix (.) runs here instead of being sent, e.g. 'mining masters => .toggle item-info on'. Easiest with .onjoin add <command> on the plot.")
        .defaultValue(List.of())
        .build()
    );

    private final Setting<Integer> delay = sgGeneral.add(new IntSetting.Builder()
        .name("delay")
        .description("Ticks to wait after joining the plot before the first command, and between commands (20 = 1 second).")
        .defaultValue(40)
        .range(0, 400)
        .sliderRange(0, 100)
        .build()
    );

    private final Setting<String> joinMessage = sgGeneral.add(new StringSetting.Builder()
        .name("join-message-regex")
        .description("The chat line DF sends when you join a plot. Group 1 is the plot name.")
        .defaultValue("(?i)^\\W*joined game:?\\s*(.+?)(?:\\s+by\\s+\\S+)?\\.?\\s*$")
        .build()
    );

    private final Setting<Boolean> miningMasters = sgGeneral.add(new BoolSetting.Builder()
        .name("detect-mining-masters")
        .description("Also count arriving on the Mining Masters plot (seen from the sidebar or position) as a plot join, for when DF sends no join message, e.g. joining through mmnw.diamondfire.games.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> notify = sgGeneral.add(new BoolSetting.Builder()
        .name("notify")
        .description("Say in chat which plot was joined and how many commands are being sent.")
        .defaultValue(false)
        .build()
    );

    private static final String MINING_MASTERS = "Mining Masters";

    private final ArrayDeque<String> queue = new ArrayDeque<>();
    /** The plot you last joined (from DF's join message, or Mining Masters), "" if none yet. */
    private String lastPlot = "";

    public String lastPlot() {
        return lastPlot;
    }

    public List<String> lines() {
        return commands.get();
    }

    public void setLines(List<String> l) {
        commands.set(l);
        meteordevelopment.meteorclient.systems.Systems.save();
    }
    private int timer;
    private boolean wasOnPlot;
    private long firedAt;
    private String compiledFrom;
    private Pattern compiled;

    public OnJoinDf() {
        super(ReachThroughAddon.CATEGORY, "on-join-df",
            "Runs commands when you join a plot on DiamondFire. Use 'plot regex => command' to run a command only on some plots.");
        title = "On Join";
    }

    @Override
    public void onActivate() {
        queue.clear();
        wasOnPlot = ServerInfo.onPlot(); // already there: don't fire just for turning it on
    }

    @EventHandler
    private void onGameJoined(GameJoinedEvent event) {
        queue.clear();
        wasOnPlot = false;
    }

    @EventHandler
    private void onChat(ReceiveMessageEvent event) {
        if (event.getMessage() == null || !ServerInfo.onDiamondFire()) return;
        Pattern p = pattern();
        if (p == null) return;
        Matcher m = p.matcher(event.getMessage().getString().strip());
        if (!m.find()) return;
        String plot = m.groupCount() >= 1 && m.group(1) != null ? m.group(1).strip() : "";
        joined(plot);
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        boolean df = ServerInfo.onDiamondFire();
        boolean onPlot = df && ServerInfo.onPlot();
        if (miningMasters.get() && onPlot && !wasOnPlot && System.currentTimeMillis() - firedAt > 15_000) joined(MINING_MASTERS);
        wasOnPlot = onPlot;

        if (queue.isEmpty() || mc.player == null || mc.getConnection() == null) return;
        if (!df) { queue.clear(); return; }
        if (timer-- > 0) return;
        String cmd = queue.poll();
        String prefix = meteordevelopment.meteorclient.systems.config.Config.get().prefix.get();
        if (!prefix.isEmpty() && cmd.startsWith(prefix)) {
            // an Asteroid command: run it here, never send it to the server
            try {
                meteordevelopment.meteorclient.commands.Commands.dispatch(cmd.substring(prefix.length()));
            } catch (Exception e) {
                Notices.warn(this, "On join: %s failed (%s)", cmd, e.getMessage());
            }
            timer = 1; // local: no need to wait like for the server
            return;
        }
        ChatUtils.sendPlayerMsg(cmd);
        timer = delay.get();
    }

    private void joined(String plot) {
        // the join message and the Mining Masters detection can both see the same join
        if (System.currentTimeMillis() - firedAt < 5_000) return;
        firedAt = System.currentTimeMillis();
        lastPlot = plot;
        queue.clear();
        for (String line : commands.get()) {
            String cmd = line.strip();
            int arrow = cmd.indexOf("=>");
            if (arrow >= 0) {
                String rule = cmd.substring(0, arrow).strip();
                cmd = cmd.substring(arrow + 2).strip();
                try {
                    if (!rule.isEmpty() && !Pattern.compile(rule, Pattern.CASE_INSENSITIVE).matcher(plot).find()) continue;
                } catch (PatternSyntaxException e) {
                    Notices.warn(this, "Bad plot regex: %s", rule);
                    continue;
                }
            }
            if (!cmd.isEmpty()) queue.add(cmd);
        }
        timer = delay.get();
        if (notify.get()) Notices.info(this, "Joined %s: sending %d command(s).", plot.isEmpty() ? "a plot" : plot, queue.size());
    }

    private Pattern pattern() {
        String src = joinMessage.get();
        if (!src.equals(compiledFrom)) {
            compiledFrom = src;
            try {
                compiled = src.isBlank() ? null : Pattern.compile(src);
            } catch (PatternSyntaxException e) {
                compiled = null;
                Notices.warn(this, "Bad join-message-regex: %s", e.getDescription());
            }
        }
        return compiled;
    }
}
