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

    /**
     * The New World plot's spawn as of 2026-12-17; the plot (up to 1001 wide) is within PLOT_RADIUS of it. DiamondFire
     * moves plots now and then, always by whole 1024-block steps (+6144 X on 2026-12-17, -16384 X on 2026-12-20), so
     * the shift from here is followed on its own: see plotShiftX / plotShiftZ.
     */
    private static final double PLOT_X = 5260184, PLOT_Z = 5243495, PLOT_RADIUS = 1000;
    private static final int PLOT_STEP = 1024;
    private static final java.nio.file.Path SHIFT_FILE = net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir()
        .resolve("mining-master").resolve("plot-shift.properties");
    private static int shiftX, shiftZ;
    private static boolean shiftLoaded;

    /** How far (blocks) the New World plot is from where it was on 2026-12-17; Mine Area moves its boxes to match. */
    public static int plotShiftX() { loadShift(); return shiftX; }
    public static int plotShiftZ() { loadShift(); return shiftZ; }

    private static void loadShift() {
        if (shiftLoaded) return;
        shiftLoaded = true;
        try {
            if (!java.nio.file.Files.exists(SHIFT_FILE)) return;
            java.util.Properties p = new java.util.Properties();
            try (var in = java.nio.file.Files.newBufferedReader(SHIFT_FILE)) { p.load(in); }
            shiftX = Integer.parseInt(p.getProperty("x", "0").trim());
            shiftZ = Integer.parseInt(p.getProperty("z", "0").trim());
        } catch (Exception ignored) {}
    }

    /**
     * Joined through the New World address and the scoreboard says Mining Masters, but you're not on the plot's spot:
     * the plot moved. You arrive at its spawn, so the move is the whole 1024 steps between here and the old spawn.
     */
    private static void followPlot(Minecraft mc) {
        if (mc.getCurrentServer() == null || !mc.getCurrentServer().ip.toLowerCase(Locale.ROOT).contains("mmnw")) return;
        double dx = mc.player.getX() - PLOT_X, dz = mc.player.getZ() - PLOT_Z;
        int nx = (int) Math.round(dx / PLOT_STEP) * PLOT_STEP, nz = (int) Math.round(dz / PLOT_STEP) * PLOT_STEP;
        if (Math.abs(dx - nx) > 300 || Math.abs(dz - nz) > 300) return; // not near a spawn spot: wait
        if (nx == shiftX && nz == shiftZ) return;
        LOG.info("Mining Masters: New World plot moved: {} {} from where it was (was {} {})", nx, nz, shiftX, shiftZ);
        shiftX = nx;
        shiftZ = nz;
        try {
            java.nio.file.Files.createDirectories(SHIFT_FILE.getParent());
            java.nio.file.Files.writeString(SHIFT_FILE, "# How far the New World plot moved since 2026-12-17 (blocks); Mine Area follows it\nx=" + nx + "\nz=" + nz + "\n");
        } catch (java.io.IOException ignored) {}
    }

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
        loadShift();
        boolean here = Math.abs(mc.player.getX() - PLOT_X - shiftX) <= PLOT_RADIUS && Math.abs(mc.player.getZ() - PLOT_Z - shiftZ) <= PLOT_RADIUS;
        if (named && !here) {
            followPlot(mc);
            here = Math.abs(mc.player.getX() - PLOT_X - shiftX) <= PLOT_RADIUS && Math.abs(mc.player.getZ() - PLOT_Z - shiftZ) <= PLOT_RADIUS;
        }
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
