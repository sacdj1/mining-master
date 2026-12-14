package com.sacdj.reachthrough;

import net.minecraft.client.Minecraft;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;

import java.util.Locale;
import java.util.regex.Pattern;

/** Bits of server info other modules read (tab list header/footer, set by ClientPacketListenerMixin). */
public final class ServerInfo {
    public static volatile String tabHeader = "", tabFooter = "";

    private static final Pattern PLOT_ADDRESS = Pattern.compile("(?i)^mmnw\\.diamondfire\\.games(:\\d+)?$");

    private ServerInfo() {}

    /**
     * True while you're on DiamondFire's Mining Masters plot: joined through mmnw.diamondfire.games, or the
     * sidebar title says Mining Masters. Plot-only features check this.
     */
    public static boolean onPlot() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.getCurrentServer() == null) return false;
        if (PLOT_ADDRESS.matcher(mc.getCurrentServer().ip.trim()).matches()) return true;
        Objective obj = mc.level.getScoreboard().getDisplayObjective(DisplaySlot.SIDEBAR);
        return obj != null && obj.getDisplayName().getString().toLowerCase(Locale.ROOT).contains("mining masters");
    }
}
