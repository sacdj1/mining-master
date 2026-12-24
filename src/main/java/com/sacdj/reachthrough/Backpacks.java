package com.sacdj.reachthrough;

import com.sacdj.reachthrough.hud.StatusHud;
import com.sacdj.reachthrough.modules.GuiHelpers;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What's inside your backpacks and your accessory bag. Mining Masters keeps their contents on the server, so the
 * client only sees them while one is open: each time one is open its items are remembered and saved to
 * mining-master/backpacks.nbt. A backpack is remembered by its name (the one in your hand when it opened, else the
 * menu title); the accessory bag under ACCESSORIES. Modules that count what you own (Crafting Helper, goals, museum
 * can-donate) add the backpacks you're carrying; the Backpacks and Accessory Bag HUD elements list them. Two
 * backpacks with the same name share one memory (the last one opened).
 */
public final class Backpacks {
    private Backpacks() {}

    private static final Logger LOG = LoggerFactory.getLogger("Mining Master");
    private static final Path FILE = FabricLoader.getInstance().getGameDir().resolve("mining-master").resolve("backpacks.nbt");
    private static final Pattern NOT_A_BAG = Pattern.compile("(?i)^viewing .+ recipe$|^recipes?$|recipe book|crafting");
    private static final Pattern ACC_POINTS = Pattern.compile("(\\d+)\\s*\\u2666");
    public static final String ACCESSORIES = "#accessory-bag";

    /** size = slots it has (empty ones included, filler panes not); seen = when it was last open. */
    private record Bag(List<ItemStack> items, int size, long seen) {}

    private static final Map<String, Bag> bags = new LinkedHashMap<>();
    private static boolean loaded;
    private static AbstractContainerScreen<?> openBag;
    private static String openKey;
    /** "#N" for a "Backpack #N" menu: each numbered backpack is also remembered on its own. */
    private static String openNumKey;
    private static String lastSig = "";

    private static String clean(String s) {
        return s.replaceAll("\\p{Cf}", "").strip();
    }

    private static boolean enabled() {
        GuiHelpers g = GuiHelpers.s();
        return g != null && g.readBackpacks.get();
    }

    private static String lore(ItemStack st) {
        ItemLore lore = st.get(DataComponents.LORE);
        if (lore == null) return "";
        StringBuilder sb = new StringBuilder();
        for (Component c : lore.lines()) sb.append(c.getString()).append('\n');
        return sb.toString();
    }

    /** A backpack item: its name or lore says so. */
    public static boolean isBackpack(ItemStack st) {
        if (st == null || st.isEmpty()) return false;
        if (st.getHoverName().getString().toLowerCase(Locale.ROOT).contains("backpack")) return true;
        String l = lore(st).toLowerCase(Locale.ROOT);
        return l.contains("stores") && l.contains("slots");
    }

    private static boolean titleMatches(String regex, String title) {
        if (NOT_A_BAG.matcher(title).find()) return false;
        try {
            return Pattern.compile(regex).matcher(title).find();
        } catch (Exception e) {
            return false;
        }
    }

    // ---- backpack numbers: DF names each backpack's menu "Backpack #N"; the item in your hand is that backpack

    private static final Pattern NUMBER_TITLE = Pattern.compile("(?i)backpack\\s*#\\s*(\\d+)");
    private static final Path NUMBERS = FabricLoader.getInstance().getGameDir().resolve("mining-master").resolve("backpack-numbers.properties");
    private static java.util.Properties numbers;
    private static AbstractContainerScreen<?> numberSeenOn;

    private static java.util.Properties numbers() {
        if (numbers == null) {
            numbers = new java.util.Properties();
            try (var in = java.nio.file.Files.newInputStream(NUMBERS)) { numbers.load(in); } catch (Exception ignored) {}
        }
        return numbers;
    }

    /** The backpack's own data (everything DF put on it), as a short key. */
    private static String fingerprint(ItemStack st) {
        String raw = String.valueOf(st.get(DataComponents.CUSTOM_DATA)) + "|" + st.getHoverName().getString();
        try {
            byte[] h = java.security.MessageDigest.getInstance("SHA-256").digest(raw.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return "fp." + java.util.HexFormat.of().formatHex(h, 0, 12);
        } catch (Exception e) {
            return "fp." + Integer.toHexString(raw.hashCode());
        }
    }

    private static net.minecraft.nbt.CompoundTag pbv(ItemStack st) {
        var data = st.get(DataComponents.CUSTOM_DATA);
        return data == null ? new net.minecraft.nbt.CompoundTag() : data.copyTag().getCompoundOrEmpty("PublicBukkitValues");
    }

    /** The number of this backpack (its menu's "Backpack #N"), once seen; -1 = not known yet. */
    public static int number(ItemStack st) {
        Integer cached = numberCache.get(st);
        if (cached != null) return cached;
        int n = lookupNumber(st);
        numberCache.put(st, n);
        return n;
    }

    private static final java.util.Map<ItemStack, Integer> numberCache = new java.util.WeakHashMap<>();

    private static int lookupNumber(ItemStack st) {
        if (!isBackpack(st)) return -1;
        var p = numbers();
        String key = p.getProperty("key");
        if (key != null) {
            // DF's own tag (hypercube:bp-id) is the only truth once found: a backpack without it has no number yet
            var t = pbv(st).get(key);
            if (t == null) return -1;
            String v = t.asString().orElse(t.toString()).replaceAll("[^0-9.]", "");
            try { return (int) Double.parseDouble(v); } catch (NumberFormatException e) { return -1; }
        }
        // before the tag is known: the item's data (unnumbered backpacks of one kind can look alike, so this is a guess)
        String n = p.getProperty(fingerprint(st));
        return n == null ? -1 : Integer.parseInt(n);
    }

    /** A "Backpack #N" menu is open: remember that number for the backpack in your hand. */
    private static void learnNumber(AbstractContainerScreen<?> scr, Minecraft mc) {
        if (scr == numberSeenOn) return;
        var m = NUMBER_TITLE.matcher(clean(scr.getTitle().getString()));
        if (!m.find()) return;
        numberSeenOn = scr;
        ItemStack hand = mc.player.getMainHandItem();
        if (!isBackpack(hand)) hand = mc.player.getOffhandItem();
        if (!isBackpack(hand)) return;
        int n = Integer.parseInt(m.group(1));
        var p = numbers();
        boolean changed = false;
        if (p.getProperty("key") == null) { // no need for data guesses once the tag is known
            changed = !String.valueOf(n).equals(p.getProperty(fingerprint(hand)));
            p.setProperty(fingerprint(hand), String.valueOf(n));
        }
        // a DF tag on the item holding the same number = where the number lives: read it from there from now on
        var tag = pbv(hand);
        for (String k : tag.keySet()) {
            var t = tag.get(k);
            String v = t == null ? "" : t.asString().orElse(t.toString()).replaceAll("[^0-9.]", "");
            try {
                if (!v.isEmpty() && Double.parseDouble(v) == n && !k.equals(p.getProperty("key"))) {
                    p.setProperty("key", k);
                    p.stringPropertyNames().stream().filter(x -> x.startsWith("fp.")).toList().forEach(p::remove); // old guesses
                    changed = true;
                    LOG.info("Backpacks: the number is in {}", k);
                }
            } catch (NumberFormatException ignored) {}
        }
        if (!changed) return;
        numberCache.clear();
        LOG.info("Backpacks: {} is backpack #{}", hand.getHoverName().getString(), n);
        try {
            java.nio.file.Files.createDirectories(NUMBERS.getParent());
            try (var out = java.nio.file.Files.newOutputStream(NUMBERS)) { p.store(out, "Mining Master: backpack numbers"); }
        } catch (Exception e) {
            LOG.warn("Backpacks: couldn't save backpack numbers: {}", e.toString());
        }
    }

    /** A backpack or accessory bag menu (by the GUI Helpers title patterns), whether or not reading them is on. */
    public static boolean isBagMenu(AbstractContainerScreen<?> scr) {
        GuiHelpers g = GuiHelpers.s();
        if (g == null || scr == null) return false;
        String title = clean(scr.getTitle().getString());
        return titleMatches(g.backpackMenus.get(), title) || titleMatches(g.accessoryMenus.get(), title);
    }

    /** Every tick (ActivationWatchdog): remember what's in an open backpack or accessory bag. */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        GuiHelpers g = GuiHelpers.s();
        if (mc.player != null && mc.gui.screen() instanceof AbstractContainerScreen<?> open) learnNumber(open, mc);
        if (mc.player == null || mc.level == null || g == null || !g.readBackpacks.get()) return;
        load();
        if (!(mc.gui.screen() instanceof AbstractContainerScreen<?> scr)) { openBag = null; return; }
        String title = clean(scr.getTitle().getString());
        boolean acc = titleMatches(g.accessoryMenus.get(), title);
        if (!acc && !titleMatches(g.backpackMenus.get(), title)) { openBag = null; return; }
        if (openBag != scr) {
            openBag = scr;
            ItemStack hand = mc.player.getMainHandItem();
            openKey = acc ? ACCESSORIES : (isBackpack(hand) ? clean(hand.getHoverName().getString()) : title).toLowerCase(Locale.ROOT);
            var nm = NUMBER_TITLE.matcher(title);
            openNumKey = !acc && nm.find() ? "#" + nm.group(1) : null;
        }
        List<ItemStack> items = new ArrayList<>();
        int size = 0;
        StringBuilder sig = new StringBuilder(openKey);
        for (Slot s : scr.getMenu().slots) {
            if (s.container == mc.player.getInventory()) continue;
            if (!s.hasItem()) { size++; continue; }
            ItemStack st = s.getItem();
            if (st.getHoverName().getString().isBlank()) continue; // filler panes
            if (acc && !lore(st).contains("♦") && !isAccessoryLike(st)) continue; // buttons / info items
            size++;
            items.add(st.copy());
            sig.append('|').append(st.getCount()).append('x').append(st.getHoverName().getString());
        }
        sig.append('#').append(size);
        long now = System.currentTimeMillis();
        if (sig.toString().equals(lastSig)) {
            Bag b = bags.get(openKey);
            if (b != null && now - b.seen() > 60_000) {
                bags.put(openKey, new Bag(b.items(), b.size(), now)); // keep "seen" fresh, cheaply
                if (openNumKey != null) bags.put(openNumKey, new Bag(b.items(), b.size(), now));
            }
            return;
        }
        lastSig = sig.toString();
        bags.put(openKey, new Bag(items, size, now));
        if (openNumKey != null) bags.put(openNumKey, new Bag(items, size, now)); // per backpack, for the hover preview
        save();
    }

    private static boolean isAccessoryLike(ItemStack st) {
        return lore(st).toLowerCase(Locale.ROOT).contains("ᴀᴄᴄᴇꜱꜱᴏʀʏ"); // "ᴀᴄᴄᴇꜱꜱᴏʀʏ"
    }

    /** The names (lower case) of the backpacks you're carrying, in inventory order. */
    private static Set<String> carriedNames() {
        Minecraft mc = Minecraft.getInstance();
        Set<String> carried = new LinkedHashSet<>();
        if (mc.player == null) return carried;
        var inv = mc.player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (isBackpack(st)) carried.add(clean(st.getHoverName().getString()).toLowerCase(Locale.ROOT));
        }
        return carried;
    }

    /** Backpacks can hold backpacks: look inside those too (GUI Helpers nested-backpacks). */
    private static boolean nested() {
        GuiHelpers g = GuiHelpers.s();
        return g == null || g.nestedBackpacks.get();
    }

    /** A backpack's memory key: its number if known ("#N"), else its name. */
    private static String keyOf(ItemStack st) {
        int n = number(st);
        if (n >= 0 && bags.containsKey("#" + n)) return "#" + n;
        return clean(st.getHoverName().getString()).toLowerCase(Locale.ROOT);
    }

    /** Adds a backpack's remembered items (and, with nesting, those of the backpacks inside it) to out. */
    private static void addContents(ItemStack backpack, List<ItemStack> out, Set<String> seen, int depth) {
        String k = keyOf(backpack);
        if (!seen.add(k)) return; // already counted (or a loop)
        Bag b = bags.get(k);
        if (b == null) return;
        out.addAll(b.items());
        if (!nested() || depth >= 6) return;
        for (ItemStack it : b.items()) if (isBackpack(it)) addContents(it, out, seen, depth + 1);
    }

    /** What's remembered inside one backpack (and, with nested-backpacks, the backpacks in it); empty if not known. */
    public static List<ItemStack> contentsOf(ItemStack backpack) {
        List<ItemStack> out = new ArrayList<>();
        if (!enabled() || !isBackpack(backpack)) return out;
        load();
        addContents(backpack, out, new java.util.HashSet<>(), 0);
        return out;
    }

    /** The remembered items of the backpacks you're carrying, and of backpacks inside them (empty if read-backpacks is off). */
    public static List<ItemStack> carriedItems() {
        Minecraft mc = Minecraft.getInstance();
        List<ItemStack> out = new ArrayList<>();
        if (mc.player == null || !enabled()) return out;
        load();
        Set<String> seen = new java.util.HashSet<>();
        var inv = mc.player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (isBackpack(st)) addContents(st, out, seen, 0);
        }
        // a backpack menu titled differently from its item: count it too while it's open
        if (openBag != null && mc.gui.screen() == openBag && openKey != null && !openKey.equals(ACCESSORIES) && !seen.contains(openKey)
            && !(openNumKey != null && seen.contains(openNumKey))) {
            Bag b = bags.get(openKey);
            if (b != null) out.addAll(b.items());
        }
        return out;
    }

    /** Item name -> count in your carried backpacks. */
    public static Map<String, Integer> carriedCounts() {
        Map<String, Integer> out = new HashMap<>();
        for (ItemStack st : carriedItems()) out.merge(st.getHoverName().getString(), st.getCount(), Integer::sum);
        return out;
    }

    /** How many backpacks you carry that were never opened (so their items aren't known). */
    public static int unknownCarried() {
        if (!enabled()) return 0;
        load();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return 0;
        List<ItemStack> packs = new ArrayList<>();
        var inv = mc.player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) if (isBackpack(inv.getItem(i))) packs.add(inv.getItem(i));
        if (nested()) for (ItemStack it : carriedItems()) if (isBackpack(it)) packs.add(it);
        Set<String> keys = new java.util.HashSet<>();
        int n = 0;
        for (ItemStack p : packs) if (keys.add(keyOf(p)) && !bags.containsKey(keyOf(p))) n++;
        return n;
    }

    // ---- hover preview

    /** The hover preview for a backpack: by its number if known, else by its name (shared by same-named ones). Null = not a backpack. */
    public static com.sacdj.reachthrough.tooltip.BackpackTooltip hoverTooltip(ItemStack st, int columns) {
        if (!isBackpack(st)) return null;
        load();
        List<com.sacdj.reachthrough.tooltip.BackpackTooltip.Section> sections = new ArrayList<>();
        section(st, sections, new java.util.HashSet<>(), 0, null);
        return new com.sacdj.reachthrough.tooltip.BackpackTooltip(sections, columns);
    }

    /** One backpack's part of the hover preview, then (nested-backpacks) one per backpack inside it. */
    private static void section(ItemStack st, List<com.sacdj.reachthrough.tooltip.BackpackTooltip.Section> out, Set<String> seen, int depth, String label) {
        int n = number(st);
        Bag b = n >= 0 ? bags.get("#" + n) : null;
        String note = "";
        if (b == null) {
            b = bags.get(clean(st.getHoverName().getString()).toLowerCase(Locale.ROOT));
            if (b != null && n < 0) note = " (by name)";
            else if (b != null) note = " (by name, may be another)";
        }
        String who = label == null ? "" : label + ": ";
        if (b == null) {
            out.add(new com.sacdj.reachthrough.tooltip.BackpackTooltip.Section(who + "not opened yet" + (label == null ? ": open it once to see its items" : ""), 0xFFAAAAAA, List.of(), depth));
            return;
        }
        if (!seen.add(n >= 0 ? "#" + n : clean(st.getHoverName().getString()).toLowerCase(Locale.ROOT))) return;
        // add up same items so the preview stays small (backpacks stay apart: each is its own)
        Map<String, ItemStack> merged = new LinkedHashMap<>();
        List<ItemStack> inner = new ArrayList<>();
        int i = 0;
        for (ItemStack it : b.items()) {
            if (isBackpack(it)) { merged.put("bp" + i++, it.copy()); inner.add(it); continue; }
            String k = it.getHoverName().getString() + "\u0000" + it.getItem();
            ItemStack m = merged.get(k);
            if (m == null) merged.put(k, it.copy());
            else m.setCount(m.getCount() + it.getCount());
        }
        int used = b.items().size();
        String head = who + (merged.isEmpty() ? "Empty \u00b7 " : used + "/" + b.size() + " slots \u00b7 ") + ago(b.seen()) + note;
        int col = b.size() > 0 && used >= b.size() ? 0xFFFF5555 : 0xFFAAAAAA;
        out.add(new com.sacdj.reachthrough.tooltip.BackpackTooltip.Section(head, col, new ArrayList<>(merged.values()), depth));
        if (!nested() || depth >= 3) return;
        for (ItemStack it : inner) {
            int in = number(it);
            section(it, out, seen, depth + 1, (in >= 0 ? "#" + in + " " : "") + clean(it.getHoverName().getString()));
        }
    }

    // ---- HUD elements

    private static String ago(long t) {
        long s = (System.currentTimeMillis() - t) / 1000;
        if (s < 60) return "just now";
        if (s < 3600) return (s / 60) + "m ago";
        if (s < 86400) return (s / 3600) + "h ago";
        return (s / 86400) + "d ago";
    }

    private static String title(String key) {
        if (key.isEmpty()) return key;
        StringBuilder sb = new StringBuilder();
        for (String w : key.split(" ")) if (!w.isEmpty()) sb.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1)).append(' ');
        return sb.toString().strip();
    }

    /** Backpacks HUD: each backpack you carry, its slots and its items (added up). */
    /** One backpack in the Backpacks HUD, then (with nested-backpacks) each backpack inside it, indented under it. */
    private static void hudBag(ItemStack backpack, List<StatusHud.Line> out, Set<String> seen, int depth, int max) {
        String k = keyOf(backpack);
        String pad = "  ".repeat(depth);
        if (!seen.add(k)) return; // already listed (or a loop)
        Bag b = bags.get(k);
        if (b == null) {
            out.add(new StatusHud.Line(pad + title(k), StatusHud.WARN));
            out.add(new StatusHud.Line(pad + "  open it once to read it", StatusHud.OFF));
            return;
        }
        int used = b.items().size();
        out.add(new StatusHud.Line(pad + (depth > 0 ? "\u21B3 " : "") + title(k) + "  " + used + "/" + b.size() + " slots  · " + ago(b.seen()),
            b.size() > 0 && used >= b.size() ? StatusHud.ALERT : StatusHud.ON));
        Map<String, Integer> counts = new LinkedHashMap<>();
        Map<String, ItemStack> looks = new HashMap<>();
        List<ItemStack> inner = new ArrayList<>();
        for (ItemStack st : b.items()) {
            if (nested() && depth < 6 && isBackpack(st)) { inner.add(st); continue; } // shown as its own section below
            counts.merge(st.getHoverName().getString(), st.getCount(), Integer::sum);
            looks.putIfAbsent(st.getHoverName().getString(), st);
        }
        if (counts.isEmpty() && inner.isEmpty()) out.add(new StatusHud.Line(pad + "  (empty)", StatusHud.OFF));
        int n = 0;
        for (var e : counts.entrySet()) {
            if (n++ >= max) {
                out.add(new StatusHud.Line(pad + "  + " + (counts.size() - max) + " more", StatusHud.OFF));
                break;
            }
            out.add(new StatusHud.Line(pad + "  " + e.getValue() + "\u00D7 " + e.getKey(), itemColor(looks.get(e.getKey()))));
        }
        for (ItemStack st : inner) hudBag(st, out, seen, depth + 1, max);
    }

    /** An item's HUD line colour: the colour of its name (backpack-hud-colors), else plain. */
    private static meteordevelopment.meteorclient.utils.render.color.Color itemColor(ItemStack st) {
        var g = GuiHelpers.s();
        if (st == null || g == null || !g.backpackHudColors.get()) return StatusHud.INFO;
        Integer[] rgb = {null};
        st.getHoverName().visit((net.minecraft.network.chat.Style style, String part) -> {
            if (!part.isBlank() && style.getColor() != null) { rgb[0] = style.getColor().getValue(); return java.util.Optional.of(Boolean.TRUE); }
            return java.util.Optional.empty();
        }, net.minecraft.network.chat.Style.EMPTY);
        if (rgb[0] == null) {
            var r = st.getRarity(); // vanilla items: their rarity colour
            var tc = net.minecraft.network.chat.TextColor.fromLegacyFormat(r.color());
            Integer c = tc == null ? null : tc.getValue();
            rgb[0] = c == null ? 0xDCDCDC : c;
        }
        int v = rgb[0];
        return new meteordevelopment.meteorclient.utils.render.color.Color((v >> 16) & 255, (v >> 8) & 255, v & 255);
    }

    /** Whether the Backpacks HUD shows everything added up (its view, flipped while the swap key is held). */
    private static boolean allTogether() {
        var g = GuiHelpers.s();
        if (g == null) return false;
        boolean all = g.backpackHudView.get() == GuiHelpers.BackpackHudView.AllTogether;
        var k = g.backpackHudSwapKey.get();
        boolean held = k != null && k.isSet() && !(Minecraft.getInstance().gui.screen() instanceof net.minecraft.client.gui.screens.ChatScreen)
            && (k.isKey() ? com.mojang.blaze3d.platform.InputConstants.isKeyDown(k.getValue()) : k.isPressed());
        return all != held;
    }

    /** All together: your inventory (backpacks left out) plus every carried backpack and those inside them. */
    private static void totalLines(List<StatusHud.Line> out) {
        Minecraft mc = Minecraft.getInstance();
        Map<String, Integer> counts = new HashMap<>();
        Map<String, ItemStack> looks = new HashMap<>();
        List<ItemStack> all = new ArrayList<>();
        var inv = mc.player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) all.add(inv.getItem(i));
        all.addAll(carriedItems());
        int stacks = 0;
        for (ItemStack st : all) {
            if (st == null || st.isEmpty() || isBackpack(st)) continue;
            String name = clean(st.getHoverName().getString());
            counts.merge(name, st.getCount(), Integer::sum);
            looks.putIfAbsent(name, st);
            stacks++;
        }
        int unknown = unknownCarried();
        out.add(new StatusHud.Line("All items  " + counts.size() + " kinds" + (unknown > 0 ? "  · " + unknown + " backpack(s) not read yet" : ""),
            unknown > 0 ? StatusHud.WARN : StatusHud.ON));
        if (stacks == 0) { out.add(new StatusHud.Line("  (nothing)", StatusHud.OFF)); return; }
        List<Map.Entry<String, Integer>> sorted = new ArrayList<>(counts.entrySet());
        sorted.sort((a, b) -> b.getValue() != a.getValue().intValue() ? Integer.compare(b.getValue(), a.getValue()) : a.getKey().compareToIgnoreCase(b.getKey()));
        int max = GuiHelpers.s().backpackHudTotalItems.get();
        for (int i = 0; i < sorted.size(); i++) {
            if (i >= max) { out.add(new StatusHud.Line("  + " + (sorted.size() - max) + " more", StatusHud.OFF)); break; }
            var e = sorted.get(i);
            out.add(new StatusHud.Line("  " + e.getValue() + "\u00D7 " + e.getKey(), itemColor(looks.get(e.getKey()))));
        }
    }

    public static List<StatusHud.Line> backpackLines() {
        List<StatusHud.Line> out = new ArrayList<>();
        if (!enabled()) {
            out.add(new StatusHud.Line("Backpacks: read-backpacks is off (GUI Helpers)", StatusHud.OFF));
            return out;
        }
        load();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && allTogether()) { totalLines(out); return out; }
        List<ItemStack> carried = new ArrayList<>();
        if (mc.player != null) {
            var inv = mc.player.getInventory();
            for (int i = 0; i < inv.getContainerSize(); i++) if (isBackpack(inv.getItem(i))) carried.add(inv.getItem(i));
        }
        if (carried.isEmpty()) {
            out.add(new StatusHud.Line("Backpacks: none carried", StatusHud.OFF));
            return out;
        }
        int max = GuiHelpers.s().backpackHudItems.get();
        Set<String> seen = new java.util.HashSet<>();
        for (ItemStack st : carried) hudBag(st, out, seen, 0, max);
        return out;
    }

    /** The effect text of an accessory: its lore between the type line and the rarity, joined. */
    /** The accessory bag as last seen (null = never opened, or reading is off), and when. */
    public static List<ItemStack> accessoryItems() {
        if (!enabled()) return null;
        load();
        Bag b = bags.get(ACCESSORIES);
        return b == null ? null : b.items();
    }

    public static long accessorySeen() {
        Bag b = bags.get(ACCESSORIES);
        return b == null ? 0 : b.seen();
    }

    public static String agoText(long t) {
        return ago(t);
    }

    /** What an accessory does (its lore after the first line): the first sentence, or all of it. */
    public static String effect(ItemStack st, boolean full) {
        String e = effectAll(st);
        if (full) return e;
        int dot = e.indexOf(". ");
        return dot > 0 ? e.substring(0, dot + 1) : e;
    }

    private static String effect(ItemStack st) {
        return effect(st, false);
    }

    private static String effectAll(ItemStack st) {
        ItemLore lore = st.get(DataComponents.LORE);
        if (lore == null) return "";
        List<String> lines = new ArrayList<>();
        for (Component c : lore.lines()) lines.add(c.getString().strip());
        StringBuilder sb = new StringBuilder();
        boolean in = false;
        for (int i = 1; i < lines.size(); i++) {
            String l = lines.get(i);
            if (l.isEmpty()) {
                if (in) break;
                continue;
            }
            in = true;
            sb.append(sb.length() > 0 ? " " : "").append(l);
        }
        return sb.toString();
    }

    public static int points(ItemStack st) {
        ItemLore lore = st.get(DataComponents.LORE);
        if (lore == null || lore.lines().isEmpty()) return 0;
        Matcher m = ACC_POINTS.matcher(lore.lines().get(0).getString());
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    /** Accessory Bag HUD: what's in your accessory bag, their points and effects. */
    public static List<StatusHud.Line> accessoryLines() {
        List<StatusHud.Line> out = new ArrayList<>();
        if (!enabled()) {
            out.add(new StatusHud.Line("Accessory Bag: read-backpacks is off (GUI Helpers)", StatusHud.OFF));
            return out;
        }
        load();
        Bag b = bags.get(ACCESSORIES);
        if (b == null) {
            out.add(new StatusHud.Line("Accessory Bag: open it once to read it", StatusHud.WARN));
            return out;
        }
        int pts = 0;
        for (ItemStack st : b.items()) pts += points(st);
        out.add(new StatusHud.Line("Accessory Bag  " + b.items().size() + (b.items().size() == 1 ? " item" : " items") + " · " + pts + "♦ · " + ago(b.seen()), StatusHud.ON));
        if (b.items().isEmpty()) out.add(new StatusHud.Line("  (empty)", StatusHud.OFF));
        boolean effects = GuiHelpers.s().accessoryEffects.get();
        for (ItemStack st : b.items()) {
            int p = points(st);
            String e = effects ? effect(st) : "";
            out.add(new StatusHud.Line("  " + st.getHoverName().getString() + (p > 0 ? " " + p + "♦" : "") + (e.isEmpty() ? "" : ": " + e), StatusHud.INFO));
        }
        return out;
    }

    // ---- storage

    private static void load() {
        if (loaded) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        loaded = true;
        try {
            if (!Files.exists(FILE)) return;
            CompoundTag root = NbtIo.read(FILE);
            if (root == null) return;
            var ops = mc.level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
            ListTag list = root.getListOrEmpty("bags");
            for (int i = 0; i < list.size(); i++) {
                CompoundTag t = list.getCompoundOrEmpty(i);
                String name = t.getStringOr("name", "");
                if (name.isEmpty()) continue;
                List<ItemStack> items = new ArrayList<>();
                ListTag it = t.getListOrEmpty("items");
                for (int j = 0; j < it.size(); j++) {
                    ItemStack st = ItemStack.OPTIONAL_CODEC.parse(ops, it.get(j)).result().orElse(ItemStack.EMPTY);
                    if (!st.isEmpty()) items.add(st);
                }
                bags.put(name, new Bag(items, t.getIntOr("size", items.size()), t.getLongOr("seen", 0L)));
            }
        } catch (Exception e) {
            LOG.warn("Backpacks: couldn't read {}: {}", FILE, e.toString());
        }
    }

    private static void save() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        var ops = mc.level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        ListTag list = new ListTag();
        for (var e : bags.entrySet()) {
            CompoundTag t = new CompoundTag();
            t.putString("name", e.getKey());
            t.putInt("size", e.getValue().size());
            t.putLong("seen", e.getValue().seen());
            ListTag it = new ListTag();
            for (ItemStack st : e.getValue().items()) ItemStack.OPTIONAL_CODEC.encodeStart(ops, st).result().ifPresent(it::add);
            t.put("items", it);
            list.add(t);
        }
        CompoundTag root = new CompoundTag();
        root.put("bags", list);
        try {
            Files.createDirectories(FILE.getParent());
            NbtIo.write(root, FILE);
        } catch (Exception e) {
            LOG.warn("Backpacks: couldn't save {}: {}", FILE, e.toString());
        }
    }
}
