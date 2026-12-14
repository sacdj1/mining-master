package com.sacdj.reachthrough;

import com.mojang.authlib.properties.Property;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.ObjectContents;
import net.minecraft.network.chat.contents.objects.PlayerSprite;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * DiamondFire's own break-progress bar: the action bar shows 12 player heads while you mine (left cap, 10
 * segments, right cap). A segment is empty, full, or 1/8..7/8 filled; which one is told by its skin texture.
 * The server resends it every tick while you mine and sends an empty action bar when you stop.
 */
public final class DfBreakBar {
    /** First 8 hex chars of the skin texture hash -> fill (0..1). */
    private static final Map<String, Double> SEGMENT = new HashMap<>();
    static {
        SEGMENT.put("bc240c58", 0.0);
        SEGMENT.put("b6325cc4", 1 / 8.0);
        SEGMENT.put("a8b8d083", 2 / 8.0);
        SEGMENT.put("23549960", 3 / 8.0);
        SEGMENT.put("40875293", 4 / 8.0);
        SEGMENT.put("8d36e811", 5 / 8.0);
        SEGMENT.put("a1cca186", 6 / 8.0);
        SEGMENT.put("b7cb405c", 7 / 8.0);
        SEGMENT.put("962568fb", 1.0);
    }
    private static final Pattern HASH = Pattern.compile("/texture/([0-9a-f]{8})");
    private static final long STALE_MS = 1000;

    private static double progress;
    private static long seenAt;

    private DfBreakBar() {}

    /** Every action-bar packet. */
    public static void onActionBar(Component c) {
        List<String> heads = new ArrayList<>();
        collect(c, heads);
        if (heads.size() != 12) { seenAt = 0; return; }
        double sum = 0;
        for (int i = 1; i <= 10; i++) {
            Double f = SEGMENT.get(heads.get(i));
            if (f == null) { seenAt = 0; return; }
            sum += f;
        }
        progress = Math.min(1, sum / 10);
        seenAt = System.currentTimeMillis();
    }

    /** True while DiamondFire's bar is on screen (updated within the last second). */
    public static boolean active() {
        return seenAt != 0 && System.currentTimeMillis() - seenAt <= STALE_MS;
    }

    /** 0..1, only meaningful while {@link #active()}. */
    public static double progress() {
        return progress;
    }

    public static void reset() {
        seenAt = 0;
    }

    private static void collect(Component c, List<String> out) {
        if (c.getContents() instanceof ObjectContents oc && oc.contents() instanceof PlayerSprite ps) {
            out.add(hash(ps));
        }
        for (Component s : c.getSiblings()) collect(s, out);
    }

    private static String hash(PlayerSprite ps) {
        try {
            for (Property p : ps.player().partialProfile().properties().get("textures")) {
                String json = new String(Base64.getDecoder().decode(p.value()), StandardCharsets.UTF_8);
                Matcher m = HASH.matcher(json);
                if (m.find()) return m.group(1);
            }
        } catch (Exception ignored) {
        }
        return "";
    }
}
