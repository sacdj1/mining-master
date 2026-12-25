package com.sacdj.reachthrough;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * What each DiamondFire item looks like (by hypercube:id), remembered from every item seen, so a tooltip can draw an
 * item you aren't holding (e.g. a processor output). Saved to mining-master/item-looks.nbt.
 */
public final class ItemLooks {
    private static final Path FILE = FabricLoader.getInstance().getGameDir().resolve("mining-master").resolve("item-looks.nbt");
    private static final Map<String, ItemStack> looks = new HashMap<>();
    /** Item name (lower case) -> id. */
    private static final Map<String, String> ids = new HashMap<>();
    private static CompoundTag stored;
    private static boolean dirty;
    private static long savedAt;

    private ItemLooks() {}

    /** An item with this id looks like this stack. */
    public static void learn(String id, ItemStack stack) {
        if (id == null || id.isEmpty() || stack.isEmpty()) return;
        String n = nameKey(stack.getHoverName().getString());
        if (!n.isEmpty() && !id.equals(ids.put(n, id))) dirty = true;
        if (looks.containsKey(id)) return;
        looks.put(id, stack.copyWithCount(1));
        dirty = true;
    }

    // ---- indexing every open menu, whether or not Item Info draws anything in it

    private static Object scannedScreen;
    private static int scannedSig;

    /** Every tick (ActivationWatchdog): learn every DF item in the open menu (id -> look, name -> value) when its contents change. */
    public static void scanMenu() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !(mc.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?> scr)) {
            scannedScreen = null;
            return;
        }
        int sig = 1;
        for (var sl : scr.getMenu().slots) sig = sig * 31 + System.identityHashCode(sl.getItem());
        if (scr == scannedScreen && sig == scannedSig) return;
        scannedScreen = scr;
        scannedSig = sig;
        int before = looks.size(), seen = 0;
        for (var sl : scr.getMenu().slots) if (index(sl.getItem())) seen++;
        if (looks.size() > before)
            org.slf4j.LoggerFactory.getLogger("Mining Master").info("Item index: {} new item(s) from \"{}\" ({} DF items there)",
                looks.size() - before, scr.getTitle().getString().replaceAll("\\p{Cf}", "").strip(), seen);
    }

    /** Learn one stack if it's a DF item (has hypercube:id). True = it was one. */
    public static boolean index(ItemStack st) {
        if (st == null || st.isEmpty()) return false;
        var data = st.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
        if (data == null || data.isEmpty()) return false;
        CompoundTag pbv = data.copyTag().getCompoundOrEmpty("PublicBukkitValues");
        String id = pbv.getStringOr("hypercube:id", "");
        if (id.isEmpty()) return false;
        learn(id, st);
        double value = pbv.getDoubleOr("hypercube:value", 0);
        if (value > 0) ItemWorth.learn(st.getHoverName().getString(), value);
        return true;
    }

    /** What an item with this id looks like, or null if never seen. */
    public static ItemStack get(String id) {
        ItemStack s = looks.get(id);
        if (s != null) return s;
        load();
        if (stored == null || !stored.contains(id)) return null;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return null;
        try {
            s = ItemStack.CODEC.parse(mc.level.registryAccess().createSerializationContext(NbtOps.INSTANCE), stored.get(id)).result().orElse(null);
        } catch (Exception e) {
            s = null;
        }
        if (s != null) looks.put(id, s);
        stored.remove(id); // parsed (or broken): don't try again
        return s;
    }

    private static String nameKey(String name) {
        return name.replaceAll("\\p{Cf}", "").trim().toLowerCase(java.util.Locale.ROOT);
    }

    /** Names of every DF item seen so far (on the plot, in menus, in your inventory), each word capitalised, sorted. */
    public static java.util.List<String> knownNames() {
        load();
        java.util.TreeSet<String> out = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (String n : ids.keySet()) {
            if (n.isBlank()) continue;
            StringBuilder sb = new StringBuilder();
            for (String w : n.split(" ")) {
                if (sb.length() > 0) sb.append(' ');
                sb.append(w.isEmpty() ? w : Character.toUpperCase(w.charAt(0)) + w.substring(1));
            }
            out.add(sb.toString());
        }
        return new java.util.ArrayList<>(out);
    }

    /** Name (capitalised) of every item seen, by hypercube id. */
    public static java.util.Map<String, String> namesById() {
        load();
        java.util.Map<String, String> out = new java.util.HashMap<>();
        for (String n : knownNames()) {
            String id = ids.get(nameKey(n));
            if (id != null) out.putIfAbsent(id, n);
        }
        return out;
    }

    /** The hypercube id of the item with this name, or null if never seen. */
    public static String idOf(String name) {
        load();
        return ids.get(nameKey(name));
    }

    /** What an item with this name looks like, or null if never seen. */
    public static ItemStack byName(String name) {
        load();
        String id = ids.get(nameKey(name));
        return id == null ? null : get(id);
    }

    /** One processor output: hypercube id, how many, and 1-in-N odds (1 = always). */
    public record Output(String id, int count, double oneIn) {}

    /** The processor outputs in an item's data (hypercube:processing "id:count:oneIn,..."). */
    public static java.util.List<Output> outputs(ItemStack stack) {
        java.util.List<Output> out = new java.util.ArrayList<>();
        if (stack == null) return out;
        var data = stack.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
        if (data == null) return out;
        String proc = data.copyTag().getCompoundOrEmpty("PublicBukkitValues").getStringOr("hypercube:processing", "");
        for (String part : proc.split(",")) {
            String[] o = part.split(":");
            if (o[0].isBlank()) continue;
            out.add(new Output(o[0].trim(), o.length > 1 ? (int) Math.max(1, Math.round(num(o[1]))) : 1, o.length > 2 ? num(o[2]) : 1));
        }
        return out;
    }

    private static double num(String s) {
        try { return Double.parseDouble(s.trim()); } catch (Exception e) { return 1; }
    }

    private static void load() {
        if (stored != null) return;
        stored = new CompoundTag();
        try {
            if (Files.exists(FILE)) {
                CompoundTag t = NbtIo.read(FILE);
                if (t != null) stored = t;
            }
        } catch (Exception ignored) {}
        CompoundTag names = stored.getCompoundOrEmpty("__names");
        for (String k : names.keySet()) ids.putIfAbsent(k, names.getStringOr(k, ""));
        stored.remove("__names");
    }

    /** Every tick: save new looks now and then. */
    public static void tick() {
        long now = System.currentTimeMillis();
        if (!dirty || now - savedAt < 15_000) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        savedAt = now;
        dirty = false;
        load();
        CompoundTag out = stored.copy(); // not yet parsed entries stay
        var ops = mc.level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        for (var e : looks.entrySet()) {
            try {
                Tag t = ItemStack.CODEC.encodeStart(ops, e.getValue()).result().orElse(null);
                if (t != null) out.put(e.getKey(), t);
            } catch (Exception ignored) {}
        }
        CompoundTag names = new CompoundTag();
        for (var e : ids.entrySet()) names.putString(e.getKey(), e.getValue());
        out.put("__names", names);
        try {
            Files.createDirectories(FILE.getParent());
            NbtIo.write(out, FILE);
        } catch (Exception ignored) {}
    }
}
