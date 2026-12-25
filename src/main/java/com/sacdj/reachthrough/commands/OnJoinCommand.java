package com.sacdj.reachthrough.commands;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.sacdj.reachthrough.modules.OnJoinDf;
import meteordevelopment.meteorclient.commands.Command;
import meteordevelopment.meteorclient.systems.modules.Modules;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * On Join's command list, per plot: .onjoin = list (numbered, the plot you're on marked); .onjoin add &lt;command&gt; =
 * run it whenever you join the plot you're on; .onjoin all &lt;command&gt; = on every plot; .onjoin remove &lt;n&gt;;
 * .onjoin clear (this plot's lines). Commands starting with . run Asteroid commands (.toggle item-info on).
 */
public class OnJoinCommand extends Command {
    public OnJoinCommand() {
        super("onjoin", "Commands to run when you join a plot (On Join): .onjoin add <command> (this plot) / .onjoin all <command> (every plot) / .onjoin remove <n> / .onjoin clear", "joincommands");
    }

    private static OnJoinDf m() {
        return Modules.get().get(OnJoinDf.class);
    }

    private static String rule(String line) {
        int a = line.indexOf("=>");
        return a < 0 ? null : line.substring(0, a).strip();
    }

    private static boolean forPlot(String line, String plot) {
        String r = rule(line);
        if (r == null) return true;
        try {
            return !plot.isEmpty() && Pattern.compile(r, Pattern.CASE_INSENSITIVE).matcher(plot).find();
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public void build(LiteralArgumentBuilder<ClientSuggestionProvider> builder) {
        builder.executes(ctx -> {
            OnJoinDf m = m();
            String plot = m.lastPlot();
            List<String> l = m.lines();
            info("On Join%s%s. Plot: %s.", m.isActive() ? "" : " (off: turn it on)", l.isEmpty() ? ": no commands" : "", plot.isEmpty() ? "none joined yet" : plot);
            for (int i = 0; i < l.size(); i++) info("  %d. %s%s", i + 1, l.get(i), forPlot(l.get(i), plot) && !plot.isEmpty() ? "  (runs here)" : "");
            return SINGLE_SUCCESS;
        });
        builder.then(literal("add").then(argument("command", StringArgumentType.greedyString()).executes(ctx -> {
            OnJoinDf m = m();
            String plot = m.lastPlot();
            if (plot.isEmpty()) { error("No plot joined yet: join one (or use .onjoin all <command>)."); return SINGLE_SUCCESS; }
            String cmd = StringArgumentType.getString(ctx, "command").strip();
            List<String> l = new ArrayList<>(m.lines());
            l.add(plot.replaceAll("[.*+?^${}()|\\[\\]\\\\]", "\\\\$0") + " => " + cmd); // the plot name, as a regex that matches only it
            m.setLines(l);
            info("When you join %s: %s%s", plot, cmd, m.isActive() ? "" : " (On Join is off: turn it on)");
            return SINGLE_SUCCESS;
        })));
        builder.then(literal("all").then(argument("command", StringArgumentType.greedyString()).executes(ctx -> {
            OnJoinDf m = m();
            String cmd = StringArgumentType.getString(ctx, "command").strip();
            List<String> l = new ArrayList<>(m.lines());
            l.add(cmd);
            m.setLines(l);
            info("On every plot: %s", cmd);
            return SINGLE_SUCCESS;
        })));
        builder.then(literal("remove").then(argument("n", IntegerArgumentType.integer(1)).executes(ctx -> {
            OnJoinDf m = m();
            int n = IntegerArgumentType.getInteger(ctx, "n");
            List<String> l = new ArrayList<>(m.lines());
            if (n > l.size()) { error("There are only %d lines (.onjoin lists them).", l.size()); return SINGLE_SUCCESS; }
            String gone = l.remove(n - 1);
            m.setLines(l);
            info("Removed: %s", gone);
            return SINGLE_SUCCESS;
        })));
        builder.then(literal("clear").executes(ctx -> {
            OnJoinDf m = m();
            String plot = m.lastPlot();
            if (plot.isEmpty()) { error("No plot joined yet."); return SINGLE_SUCCESS; }
            List<String> l = new ArrayList<>(m.lines());
            int before = l.size();
            l.removeIf(s -> rule(s) != null && forPlot(s, plot));
            m.setLines(l);
            info("Removed %d line(s) for %s.", before - l.size(), plot);
            return SINGLE_SUCCESS;
        }));
    }
}
