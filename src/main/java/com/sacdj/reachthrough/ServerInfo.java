package com.sacdj.reachthrough;

import net.minecraft.client.Minecraft;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;

import java.util.Locale;
import java.util.regex.Pattern;

/** Bits of server info other modules read (tab list header/footer, set by ClientPacketListenerMixin). */
public final class ServerInfo {
    public static volatile String tabHeader = "", tabFooter = "";

    private static final Pattern DF_ADDRESS = Pattern.compile("(?i)(^|\\.)(mcdiamondfire\\.com|diamondfire\\.games)\\.?(:\\d+)?$");
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("Mining Master");

    /** Middle of the Mining Masters mine (the plot moved +6144 in X on 2026-12-17); the plot (up to 1001 wide) is within PLOT_RADIUS of it. */
    private static final double PLOT_X = 5260184, PLOT_Z = 5243495, PLOT_RADIUS = 1000;

    private static long plotUntil, checkedAt;
    private static boolean plotCache, newWorldCache;
    private static String lastLogged = "";

    private ServerInfo() {}

    /** Connected to DiamondFire (any of its addresses, mmnw.diamondfire.games included). */
    public static boolean onDiamondFire() {
        Minecraft mc = Minecraft.getInstance();
        return mc.getCurrentServer() != null && DF_ADDRESS.matcher(mc.getCurrentServer().ip.trim()).find();
    }

    /**
     * True while you're on the Mining Masters plot itself. Joining through mmnw.diamondfire.games isn't enough: you can
     * /spawn or /join another plot on the same connection. So it's DiamondFire plus either the sidebar / tab list
     * naming Mining Masters, or standing on the plot's spot in the world.
     */
    public static boolean onPlot() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !onDiamondFire()) return false;
        long now = System.currentTimeMillis();
        if (now - checkedAt < 250) return plotCache;
        checkedAt = now;

        String sidebar = "";
        Objective obj = mc.level.getScoreboard().getDisplayObjective(DisplaySlot.SIDEBAR);
        if (obj != null) sidebar = obj.getDisplayName().getString();
        boolean named = (sidebar + "\n" + tabHeader + "\n" + tabFooter).toLowerCase(Locale.ROOT).contains("mining masters");
        boolean here = Math.abs(mc.player.getX() - PLOT_X) <= PLOT_RADIUS && Math.abs(mc.player.getZ() - PLOT_Z) <= PLOT_RADIUS;
        newWorldCache = here;
        // The sidebar can blink out while a world loads: hold a yes for a few seconds.
        if (named || here) plotUntil = now + 3000;
        plotCache = now < plotUntil;

        String log = plotCache + " | named=" + named + " here=" + here + " | sidebar=\"" + sidebar.strip() + "\"";
        if (!log.equals(lastLogged)) {
            lastLogged = log;
            LOG.info("On Mining Masters plot: {} | at {} {}", log, (long) mc.player.getX(), (long) mc.player.getZ());
        }
        return plotCache;
    }

    /**
     * On the Mining Masters: New World plot specifically (standing on its spot in the world), as opposed to the
     * standard Mining Masters plot, which is somewhere else on DiamondFire.
     */
    public static boolean onNewWorld() {
        return onPlot() && newWorldCache;
    }
}
