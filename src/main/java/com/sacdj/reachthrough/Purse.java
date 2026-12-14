package com.sacdj.reachthrough;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads your purse (money) from the scoreboard sidebar and/or the tab list. Shared by the Money HUD and the sell menu. */
public final class Purse {
    public enum Source { Both, Scoreboard, TabList }

    private static final Pattern CENTS = Pattern.compile("(-?\\d[\\d,]*(?:\\.\\d+)?)\\s*([kKmMbB])?\\s*¢");
    private static final Pattern NUM = Pattern.compile("(-?\\d[\\d,]*(?:\\.\\d+)?)\\s*([kKmMbB](?![a-zA-Z]))?");

    private static long at;
    private static String atKey = "";
    private static Double cache;

    private Purse() {}

    private static double num(String digits, String suffix) {
        double v = Double.parseDouble(digits.replace(",", ""));
        if (suffix != null) switch (Character.toLowerCase(suffix.charAt(0))) {
            case 'k' -> v *= 1e3;
            case 'm' -> v *= 1e6;
            case 'b' -> v *= 1e9;
            default -> {}
        }
        return v;
    }

    /** Money on one line: after the label, or (no label) the first ¢ amount. Null if this line has none. */
    private static Double in(String text, String label) {
        try {
            if (label.isEmpty()) {
                Matcher m = CENTS.matcher(text);
                return m.find() ? num(m.group(1), m.group(2)) : null;
            }
            int i = text.toLowerCase(Locale.ROOT).indexOf(label);
            if (i < 0) return null;
            Matcher m = NUM.matcher(text.substring(i + label.length()));
            return m.find() ? num(m.group(1), m.group(2)) : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Your purse (re-read 4x a second), or null if it can't be found. Empty label = first ¢ amount. */
    public static Double read(String label, Source source) {
        label = label == null ? "" : label.trim().toLowerCase(Locale.ROOT);
        String key = label + "|" + source;
        long now = System.currentTimeMillis();
        if (now - at < 250 && key.equals(atKey)) return cache;
        at = now;
        atKey = key;
        cache = null;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return null;
        if (source != Source.TabList) {
            Scoreboard sb = mc.level.getScoreboard();
            Objective obj = sb.getDisplayObjective(DisplaySlot.SIDEBAR);
            if (obj != null) {
                for (PlayerScoreEntry e : sb.listPlayerScores(obj)) {
                    if (e.isHidden()) continue;
                    Component name = e.display() != null ? e.display()
                        : PlayerTeam.formatNameForTeam(sb.getPlayersTeam(e.owner()), e.ownerName());
                    Double v = in(name.getString(), label);
                    if (v != null) return cache = v;
                }
            }
        }
        if (source != Source.Scoreboard) {
            List<String> lines = new ArrayList<>(List.of((ServerInfo.tabHeader + "\n" + ServerInfo.tabFooter).split("\n")));
            if (mc.getConnection() != null) {
                for (net.minecraft.client.multiplayer.PlayerInfo info : mc.getConnection().getListedOnlinePlayers()) {
                    if (info.getTabListDisplayName() != null) lines.add(info.getTabListDisplayName().getString());
                }
            }
            for (String text : lines) {
                Double v = in(text, label);
                if (v != null) return cache = v;
            }
        }
        return null;
    }
}
