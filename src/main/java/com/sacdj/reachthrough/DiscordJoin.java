package com.sacdj.reachthrough;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.sacdj.reachthrough.mixin.DiscordIPCAccessor;
import meteordevelopment.discordipc.Opcode;
import meteordevelopment.discordipc.Packet;
import meteordevelopment.discordipc.RichPresence;
import meteordevelopment.discordipc.connection.Connection;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Discord "Ask to Join": the presence carries a party and a join secret (the server address). When a friend
 * who also runs this mod clicks Join and you accept in Discord, Discord hands the secret to THEIR game, which
 * connects them to the plot. Vanilla players can't be pulled in: their game never hears from Discord.
 */
public final class DiscordJoin {
    private static final Logger LOG = LoggerFactory.getLogger("Mining Master/Discord");
    /** Only DiamondFire addresses are ever joined, whatever a presence's secret says. */
    private static final Pattern ALLOWED = Pattern.compile("(?i)^([a-z0-9-]+\\.)*diamondfire\\.games(:\\d{1,5})?$");

    private DiscordJoin() {}

    /** A presence that also has a party and a join secret. */
    public static final class Presence extends RichPresence {
        private final String partyId, secret;
        private final int size, max;
        public Presence(String partyId, String secret, int size, int max) {
            this.partyId = partyId;
            this.secret = secret;
            this.size = size;
            this.max = max;
        }

        @Override
        public JsonObject toJson() {
            JsonObject o = super.toJson();
            JsonObject party = new JsonObject();
            party.addProperty("id", partyId);
            JsonArray sz = new JsonArray();
            sz.add(Math.max(1, size));
            sz.add(Math.max(Math.max(1, size), max));
            party.add("size", sz);
            o.add("party", party);
            JsonObject secrets = new JsonObject();
            secrets.addProperty("join", secret);
            o.add("secrets", secrets);
            return o;
        }
    }

    /** A presence with up to 2 link buttons (Discord's limit; it refuses buttons on a presence with a join secret). Label/url pairs; blank ones are skipped. */
    public static final class LinkPresence extends RichPresence {
        private final String[] pairs;

        public LinkPresence(String... pairs) {
            this.pairs = pairs;
        }

        @Override
        public JsonObject toJson() {
            JsonObject o = super.toJson();
            JsonArray buttons = buttons(pairs);
            if (!buttons.isEmpty()) o.add("buttons", buttons);
            return o;
        }
    }

    /** Label/url pairs -> Discord buttons (max 2, labels max 32 chars, http(s) urls only). */
    public static JsonArray buttons(String... pairs) {
        JsonArray out = new JsonArray();
        for (int i = 0; i + 1 < pairs.length && out.size() < 2; i += 2) {
            String label = pairs[i] == null ? "" : pairs[i].trim(), url = pairs[i + 1] == null ? "" : pairs[i + 1].trim();
            if (label.isEmpty() || !(url.startsWith("https://") || url.startsWith("http://"))) continue;
            JsonObject b = new JsonObject();
            b.addProperty("label", label.length() > 32 ? label.substring(0, 32) : label);
            b.addProperty("url", url);
            out.add(b);
        }
        return out;
    }

    public static boolean allowed(String address) {
        return address != null && ALLOWED.matcher(address.trim()).matches();
    }

    /** Every packet from Discord (the library's reader thread). */
    public static void onPacket(Packet p) {
        if (p.opcode() != Opcode.Frame || p.data() == null || !p.data().has("evt") || p.data().get("evt").isJsonNull()) return;
        String evt = p.data().get("evt").getAsString();
        try {
            switch (evt) {
                case "ERROR" -> {
                    JsonObject d = p.data().getAsJsonObject("data");
                    LOG.warn("Discord refused a command: {}", d);
                }
                case "READY" -> {
                    subscribe("ACTIVITY_JOIN");
                    subscribe("ACTIVITY_JOIN_REQUEST");
                }
                case "ACTIVITY_JOIN" -> {
                    String secret = p.data().getAsJsonObject("data").get("secret").getAsString();
                    Minecraft.getInstance().execute(() -> join(secret));
                }
                case "ACTIVITY_JOIN_REQUEST" -> {
                    JsonObject user = p.data().getAsJsonObject("data").getAsJsonObject("user");
                    String name = user != null && user.has("username") ? user.get("username").getAsString() : "Someone";
                    Minecraft.getInstance().execute(() -> chat("§b" + name + "§7 asked to join you on Discord. Accept it in Discord."));
                }
                default -> {}
            }
        } catch (Exception e) {
            LOG.warn("Discord {} event not understood: {}", evt, e.toString());
        }
    }

    private static void subscribe(String evt) {
        Connection c = DiscordIPCAccessor.reachthrough$connection();
        if (c == null) return;
        JsonObject o = new JsonObject();
        o.addProperty("cmd", "SUBSCRIBE");
        o.addProperty("evt", evt);
        o.addProperty("nonce", UUID.randomUUID().toString());
        c.write(Opcode.Frame, o);
    }

    private static void join(String address) {
        Minecraft mc = Minecraft.getInstance();
        if (!allowed(address)) {
            LOG.warn("Ignored a Discord join to a non-DiamondFire address: {}", address);
            chat("§cIgnored a Discord join to " + address + " (only DiamondFire addresses are joined).");
            return;
        }
        ServerData cur = mc.getCurrentServer();
        if (mc.level != null && cur != null && cur.ip.equalsIgnoreCase(address)) {
            chat("§7You're already on " + address + ".");
            return;
        }
        LOG.info("Joining {} from Discord", address);
        if (mc.level != null) mc.disconnect(new TitleScreen(), false);
        ConnectScreen.startConnecting(new TitleScreen(), mc, ServerAddress.parseString(address),
            new ServerData("Mining Masters", address, ServerData.Type.OTHER), false, null);
    }

    private static void chat(String msg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.sendSystemMessage(Component.literal("§a[Discord] §r" + msg));
    }
}
