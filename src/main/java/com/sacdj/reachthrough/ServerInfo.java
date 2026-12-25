package com.sacdj.reachthrough;

import net.minecraft.client.Minecraft;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;

import java.util.Locale;
import java.util.regex.Pattern;

/** Bits of server info other modules read (tab list header/footer, set by ClientPacketListenerMixin). */
public final class ServerInfo {
    public static volatile String tabHeader = "", tabFooter = "";
    /** The same, with their colours (Tab List Stats reads each stat symbol's colour). */
    public static volatile net.minecraft.network.chat.Component tabHeaderText = net.minecraft.network.chat.Component.empty(), tabFooterText = net.minecraft.network.chat.Component.empty();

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

    // /locate check: DiamondFire's own answer to "/locate <you>" names the plot (id, name, owner), which no plot can
    // fake, unlike the sidebar text or the tab list. Plot features only count once it says Mining Masters.
    private static final java.util.Set<Long> PLOT_IDS = java.util.Set.of(207030L); // Mining Masters: New World
    private static final String PLOT_OWNER = "Synfall";
    private static final Pattern LOCATE = Pattern.compile("(?s)(\\w+) (?:is|are) currently (\\w+) on:\\s*(?:\\n)?\\s*\u2192\\s*(.*?)\\[(\\d+)\\].*?Owner:\\s*(\\w+)");
    /** NONE: not asked this visit yet. ASKED: waiting. OK / NOT_MM: DiamondFire answered. NO_ANSWER: none came, the usual check counts. */
    private enum Check { NONE, ASKED, OK, NOT_MM, NO_ANSWER }
    private static volatile Check check = Check.NONE;
    private static long claimAt, askedAt;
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
        if (named && !here && confirmed()) { // only a confirmed plot may move Mine Area
            followPlot(mc);
            here = Math.abs(mc.player.getX() - PLOT_X - shiftX) <= PLOT_RADIUS && Math.abs(mc.player.getZ() - PLOT_Z - shiftZ) <= PLOT_RADIUS;
        }
        newWorldCache = here;
        // The sidebar can blink out while a world loads: hold a yes for a few seconds.
        if (named || here) plotUntil = now + 3000;
        boolean was = plotCache;
        plotCache = now < plotUntil;
        if (!plotCache) check = Check.NONE; // left: the next visit asks again
        else if (!was) claimAt = now;
        // One /locate per visit, never more: sent 1.5 s after you arrive. No answer in 10 s = trust the usual check.
        if (plotCache && check == Check.NONE && now - claimAt > 1500) {
            check = Check.ASKED;
            askedAt = now;
            mc.getConnection().sendCommand("locate " + mc.player.getName().getString());
            LOG.info("Mining Masters plot: asking /locate once to confirm");
        } else if (check == Check.ASKED && now - askedAt > 10000) {
            check = Check.NO_ANSWER;
            LOG.info("Mining Masters plot: no /locate answer, going by the sidebar / position");
        }

        String log = plotCache + " | named=" + named + " here=" + here + " | sidebar=\"" + sidebar.strip() + "\"";
        if (!log.equals(lastLogged)) {
            lastLogged = log;
            LOG.info("On Mining Masters plot: {} | at {} {}", log, (long) mc.player.getX(), (long) mc.player.getZ());
        }
        return plotCache && confirmed();
    }

    private static boolean confirmed() {
        return check == Check.OK || check == Check.NO_ANSWER;
    }

    /** The sidebar / spot say Mining Masters and the /locate answer is still on its way (don't pause anything yet). */
    public static boolean plotPending() {
        onPlot();
        return plotCache && (check == Check.NONE || check == Check.ASKED);
    }

    /** True once /locate has confirmed this is the Mining Masters plot (this visit). */
    public static boolean plotConfirmed() {
        return check == Check.OK;
    }

    /**
     * A chat line: if it's DiamondFire's /locate answer about you, read which plot you're on. True = hide it (it
     * answers the /locate we sent ourselves).
     */
    public static boolean onChat(String text) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !text.contains(" currently ")) return false;
        java.util.regex.Matcher m = LOCATE.matcher(text);
        // About yourself DiamondFire says "You are currently ...", about others "<name> is currently ..."
        if (!m.find() || !(m.group(1).equals("You") || m.group(1).equalsIgnoreCase(mc.player.getName().getString()))) return false;
        boolean ours = check == Check.ASKED;
        long id = Long.parseLong(m.group(4));
        String name = m.group(3).strip(), owner = m.group(5);
        boolean ok = PLOT_IDS.contains(id) || (owner.equalsIgnoreCase(PLOT_OWNER) && name.toLowerCase(Locale.ROOT).replaceAll("[^a-z ]", "").contains("mining masters"));
        check = ok ? Check.OK : Check.NOT_MM;
        checkedAt = 0; // re-evaluate onPlot() right away
        LOG.info("/locate: plot {} \"{}\" by {} -> {}", id, name, owner, ok ? "Mining Masters confirmed" : "not Mining Masters: plot features stay off");
        return ours; // hide only the answer to our own /locate, not one you typed
    }

    /**
     * On the Mining Masters: New World plot specifically (standing on its spot in the world), as opposed to the
     * standard Mining Masters plot, which is somewhere else on DiamondFire.
     */
    public static boolean onNewWorld() {
        return onPlot() && newWorldCache;
    }
}
