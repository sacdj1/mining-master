package com.sacdj.reachthrough.modules;

import com.sacdj.reachthrough.ReachThroughAddon;
import com.sacdj.reachthrough.alerts.ActionSetting;
import com.sacdj.reachthrough.alerts.AlertOutput;
import com.sacdj.reachthrough.alerts.AlertRule;
import com.sacdj.reachthrough.alerts.AlertRuleListSetting;
import com.sacdj.reachthrough.alerts.AlertsUi;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.StringSetting;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import java.util.UUID;
import meteordevelopment.meteorclient.events.game.ReceiveMessageEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.SoundEventListSetting;
import meteordevelopment.meteorclient.settings.StringListSetting;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.render.MeteorToast;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Alerts for Mining Masters, modelled on VL+'s Alerts: built-in triggers for things you'd otherwise miss while mining
 * (a Processor job finishes or sits idle, a full inventory, a rare drop, a cooldown ending) plus your own rules that
 * watch chat, the action bar, titles/subtitles, boss bars and the sidebar. Every alert can be a sound (registered or
 * any .ogg file), a toast, a desktop notification, HUD text (Alerts HUD element), text to speech and/or a chat line.
 */
@Works(Works.Where.MiningMasters)
public class Alerts extends Module {
    private final SettingGroup sgHow = settings.createGroup("How");
    private final SettingGroup sgWhen = settings.createGroup("When");
    private final SettingGroup sgRules = settings.createGroup("Custom Rules");
    private final SettingGroup sgSystem = settings.createGroup("Desktop Notification");

    // ---- How (sound settings are shared with rules whose sound is Default)

    private final Setting<Boolean> sound = sgHow.add(new BoolSetting.Builder()
        .name("sound")
        .description("Play a sound for the built-in alerts below.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> useCustomFile = sgHow.add(new BoolSetting.Builder()
        .name("use-custom-sound-file")
        .description("Play an .ogg file from your computer instead of a game sound (also for rules whose sound is Default).")
        .defaultValue(false)
        .build());

    private final Setting<List<SoundEvent>> soundEvent = sgHow.add(new SoundEventListSetting.Builder()
        .name("sound-event")
        .description("Which game sound. Pick several to get a random one each time.")
        .defaultValue(List.of(SoundEvents.NOTE_BLOCK_BELL.value()))
        .visible(() -> !useCustomFile.get())
        .build());

    private final Setting<String> customFile = sgHow.add(new StringSetting.Builder()
        .name("custom-sound-file")
        .description("Path to the .ogg file. Use the button below to pick one.")
        .defaultValue("")
        .visible(useCustomFile::get)
        .build());

    private final Setting<Boolean> chooseFile = sgHow.add(new ActionSetting.Builder()
        .name("choose-custom-sound-file")
        .description("Pick an .ogg file from your computer.")
        .buttonText("Choose File...")
        .action(() -> AlertsUi.chooseOgg(this.customFile.get(), this.customFile::set))
        .visible(useCustomFile::get)
        .build());

    private final Setting<Double> volume = sgHow.add(new DoubleSetting.Builder()
        .name("volume")
        .description("Multiplies the sound's own volume (on top of your Master slider).")
        .defaultValue(1)
        .range(0, 2)
        .sliderRange(0, 2)
        .visible(() -> !this.overrideVolume.get())
        .build());

    private final Setting<Boolean> overrideVolume = sgHow.add(new BoolSetting.Builder()
        .name("override-volume")
        .description("Play at the amount below whatever your Master slider is set to (Master still caps it: a muted game stays muted).")
        .defaultValue(false)
        .build());

    private final Setting<Double> overrideAmount = sgHow.add(new DoubleSetting.Builder()
        .name("override-volume-amount")
        .description("1 = as loud as the game allows.")
        .defaultValue(1)
        .range(0, 1)
        .sliderRange(0, 1)
        .visible(overrideVolume::get)
        .build());

    private final Setting<Double> pitch = sgHow.add(new DoubleSetting.Builder()
        .name("pitch")
        .defaultValue(1.2)
        .range(0.5, 2)
        .sliderRange(0.5, 2)
        .build());

    private final Setting<Boolean> testSound = sgHow.add(new ActionSetting.Builder()
        .name("test-sound")
        .description("Play the sound once, with the settings above.")
        .buttonText("Test Sound")
        .action(() -> this.playDefault(1))
        .build());

    private final Setting<Boolean> toast = sgHow.add(new BoolSetting.Builder()
        .name("toast")
        .description("A popup in the top right corner, for the built-in alerts.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> systemNotif = sgHow.add(new BoolSetting.Builder()
        .name("desktop-notification")
        .description("A notification from your operating system, for the built-in alerts (see Desktop Notification for when).")
        .defaultValue(false)
        .build());

    private final Setting<Boolean> hudText = sgHow.add(new BoolSetting.Builder()
        .name("hud-text")
        .description("Show the built-in alerts in the Alerts HUD element (add it in the HUD editor).")
        .defaultValue(false)
        .build());

    private final Setting<Double> hudSeconds = sgHow.add(new DoubleSetting.Builder()
        .name("hud-text-seconds")
        .defaultValue(5)
        .range(0.5, 60)
        .sliderRange(1, 20)
        .visible(hudText::get)
        .build());

    private final Setting<Boolean> tts = sgHow.add(new BoolSetting.Builder()
        .name("text-to-speech")
        .description("Read the built-in alerts aloud.")
        .defaultValue(false)
        .build());

    private final Setting<Boolean> chat = sgHow.add(new BoolSetting.Builder()
        .name("chat-message")
        .description("A line in chat (only you see it), for the built-in alerts.")
        .defaultValue(false)
        .build());

    // ---- When

    private final Setting<Boolean> processorDone = sgWhen.add(new BoolSetting.Builder()
        .name("processor-done")
        .description("A Processor job finished (from the jobs Item Info tracks, also with the menu closed).")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> processorIdle = sgWhen.add(new BoolSetting.Builder()
        .name("processor-idle")
        .description("Reminds you every idle-minutes while a Processor slot is free (or, until the slot count is known, while nothing runs), so the Processor is always working. Only on the Mining Masters plot.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> anyFree = sgWhen.add(new BoolSetting.Builder()
        .name("remind-on-any-free-slot")
        .description("On: remind while any slot is free. Off: only while nothing at all is running. Slot counts are learned per account from the Processor menu (open it once after unlocking a slot).")
        .defaultValue(true)
        .visible(processorIdle::get)
        .build());

    private final Setting<Integer> idleMinutes = sgWhen.add(new IntSetting.Builder()
        .name("idle-minutes")
        .description("How long the Processor sits idle before the first reminder, and between reminders.")
        .defaultValue(5)
        .range(1, 60)
        .sliderRange(1, 30)
        .visible(processorIdle::get)
        .build());

    private final Setting<Boolean> idleOnce = sgWhen.add(new BoolSetting.Builder()
        .name("idle-remind-once")
        .description("Remind only once each time the Processor goes idle, instead of every idle-minutes.")
        .defaultValue(false)
        .visible(processorIdle::get)
        .build());

    private final Setting<meteordevelopment.meteorclient.utils.misc.Keybind> silenceIdleKey = sgWhen.add(new meteordevelopment.meteorclient.settings.KeybindSetting.Builder()
        .name("silence-idle-key")
        .description("Stops the processor-idle reminders until the Processor is busy again (no free slot, or something running when remind-on-any-free-slot is off). Press again to turn them back on.")
        .defaultValue(meteordevelopment.meteorclient.utils.misc.Keybind.none())
        .action(this::toggleIdleSilence)
        .visible(processorIdle::get)
        .build());

    private final Setting<Boolean> inventoryFull = sgWhen.add(new BoolSetting.Builder()
        .name("inventory-full")
        .description("Your inventory just ran out of empty slots.")
        .defaultValue(true)
        .build());

    private final Setting<Double> inventoryFullDelay = sgWhen.add(new DoubleSetting.Builder()
        .name("inventory-full-delay")
        .description("Seconds the inventory has to stay full before the alert (something filling it for a tick, then gone, doesn't count).")
        .defaultValue(1.5)
        .min(0)
        .sliderRange(0, 10)
        .visible(inventoryFull::get)
        .build());

    private final Setting<Integer> inventoryFullCooldown = sgWhen.add(new IntSetting.Builder()
        .name("inventory-full-cooldown")
        .description("Seconds before the inventory-full alert can come again (it fills up again and again while you mine and sell). 0 = every time.")
        .defaultValue(60)
        .range(0, 3600)
        .sliderRange(0, 300)
        .visible(inventoryFull::get)
        .build());

    private final Setting<Boolean> rareDrop = sgWhen.add(new BoolSetting.Builder()
        .name("rare-drop")
        .description("You picked up an item of min-rarity or rarer (not counting items you move in from menus).")
        .defaultValue(true)
        .build());

    private final Setting<Integer> minRarity = sgWhen.add(new IntSetting.Builder()
        .name("min-rarity")
        .description("1 Mundane, 2 Common, 3 Uncommon, 4 Rare, 5 Epic, 6 Legendary, 7 Mythic, 8 Divine, 9 Special.")
        .defaultValue(5)
        .range(1, 9)
        .sliderRange(1, 9)
        .visible(rareDrop::get)
        .build());

    public final Setting<List<String>> rareIgnore = sgWhen.add(new StringListSetting.Builder()
        .name("rare-drop-ignore")
        .description("Items that never count as a rare drop, by name or hypercube id (any case). Easiest with .rareignore <item>, which suggests every item the mod has seen in the game.")
        .defaultValue(new ArrayList<>())
        .visible(rareDrop::get)
        .build());

    private final Setting<Boolean> cooldownReady = sgWhen.add(new BoolSetting.Builder()
        .name("cooldown-ready")
        .description("The item you're holding came off cooldown (e.g. snowballs).")
        .defaultValue(false)
        .build());

    // ---- Custom rules

    private final Setting<List<AlertRule>> alertRules = sgRules.add(new AlertRuleListSetting.Builder()
        .name("alert-rules")
        .description("Your own alerts: each watches chat / action bar / titles / boss bars / the sidebar for a pattern and alerts you its own way.")
        .build());

    /** The old one-line rules ("where: regex => text"). Turned into alert-rules once, then emptied. */
    private final Setting<List<String>> legacyRules = sgRules.add(new StringListSetting.Builder()
        .name("rules")
        .defaultValue(new ArrayList<>())
        .visible(() -> false)
        .build());

    private final Setting<Integer> legacyCooldown = sgRules.add(new IntSetting.Builder()
        .name("rule-cooldown")
        .defaultValue(5)
        .range(0, 120)
        .visible(() -> false)
        .build());

    // ---- Desktop notification

    private final Setting<AlertOutput.FocusMode> focusMode = sgSystem.add(new EnumSetting.Builder<AlertOutput.FocusMode>()
        .name("when")
        .description("Send desktop notifications always, only while the game isn't the focused window, or only while it is.")
        .defaultValue(AlertOutput.FocusMode.OnlyUnfocused)
        .build());

    private static final String[] RARITY = {"", "Mundane", "Common", "Uncommon", "Rare", "Epic", "Legendary", "Mythic", "Divine", "Special", "", "", "", "Artifact"};

    private final Map<String, Long> jobLeft = new HashMap<>();
    private final Map<String, Integer> invCounts = new HashMap<>();
    private boolean wasFull, haveBaseline, wasOnCooldown;
    /** When the inventory-full alert last went off (inventory-full-cooldown). */
    private long fullAlertAt;
    /** When the inventory became full (0 = it isn't), and whether this full stretch already alerted. */
    private long fullSince;
    private boolean fullAlerted;
    /** When the Processor last had something running (or when we started watching). */
    private long busyAt = System.currentTimeMillis(), idleRemindedAt;
    private boolean idleSilenced;

    private void toggleIdleSilence() {
        if (!isActive() || !com.sacdj.reachthrough.ActivationWatchdog.keysFree()) return;
        idleSilenced = !idleSilenced;
        com.sacdj.reachthrough.Notices.info(this, idleSilenced ? "Processor idle reminders off until it's busy again." : "Processor idle reminders back on.");
    }
    private ItemStack cooldownItem = ItemStack.EMPTY;

    public Alerts() {
        super(ReachThroughAddon.CATEGORY, "alerts",
            "Alerts you (sound, toast, desktop notification, HUD text, text to speech, chat) when a Processor job finishes or sits idle, your inventory fills, you get a rare drop, a cooldown ends, or one of your own rules matches chat, the action bar, a title, a boss bar or the sidebar.");
    }

    @Override
    public void onActivate() {
        jobLeft.clear();
        invCounts.clear();
        haveBaseline = false;
        wasFull = false;
        wasOnCooldown = false;
        busyAt = System.currentTimeMillis();
        idleRemindedAt = 0;
        bossSeen.clear();
        lastSidebar = null;
    }

    // ---- built-in triggers

    @EventHandler
    private void onTick(TickEvent.Post event) {
        migrateLegacy();
        if (mc.player == null || mc.level == null) {
            haveBaseline = false;
            return;
        }
        pollBossBars();
        pollSidebar();
        if (processorDone.get()) checkProcessor();
        if (processorIdle.get()) checkIdle();
        if (inventoryFull.get()) checkFull();
        checkInventory();
        if (cooldownReady.get()) checkCooldown();
    }

    private void checkProcessor() {
        if (!ProcessorBars.enabled()) return;
        Map<String, Long> now = new HashMap<>();
        int i = 0;
        for (ProcessorBars.JobView j : ProcessorBars.lastSeen()) {
            String key = (i++) + "|" + j.name();
            now.put(key, j.left());
            Long before = jobLeft.get(key);
            if (before != null && before > 0 && j.left() <= 0) {
                fire("Processor", j.name() + " is done", Items.BLAST_FURNACE);
            }
        }
        jobLeft.clear();
        jobLeft.putAll(now);
    }

    /** Nothing running for idle-minutes -> remind, then again every idle-minutes until something runs. */
    private void checkIdle() {
        long now = System.currentTimeMillis();
        if (!ProcessorBars.enabled() || !com.sacdj.reachthrough.ServerInfo.onPlot()) { busyAt = now; return; }
        int slots = ProcessorBars.slotCount(), free = ProcessorBars.freeSlots(), running = ProcessorBars.running();
        boolean idle = anyFree.get() && free >= 0 ? free > 0 : running == 0;
        if (!idle) { busyAt = now; idleRemindedAt = 0; idleSilenced = false; return; }
        if (idleSilenced) return;
        long every = idleMinutes.get() * 60_000L;
        if (now - busyAt < every || now - idleRemindedAt < every) return;
        if (idleOnce.get() && idleRemindedAt != 0) return;
        idleRemindedAt = now;
        long mins = (now - busyAt) / 60_000L;
        String text = slots > 0 && running > 0 ? free + " of " + slots + " Processor slots free for " + mins + " min"
            : "Nothing processing for " + mins + " min";
        fire("Processor idle", text, Items.FURNACE);
    }

    private void checkFull() {
        var inv = mc.player.getInventory();
        boolean full = true;
        for (int i = 0; i < 36; i++) if (inv.getItem(i).isEmpty()) { full = false; break; }
        long now = System.currentTimeMillis();
        if (!full) { fullSince = 0; fullAlerted = false; }
        else if (fullSince == 0) fullSince = now;
        // full for a while (not just a tick), once per time it fills, and not again before the cooldown
        if (full && !fullAlerted && now - fullSince >= (long) (inventoryFullDelay.get() * 1000)
            && now - fullAlertAt >= inventoryFullCooldown.get() * 1000L) {
            fullAlerted = true;
            fullAlertAt = now;
            fire("Inventory full", "No empty slots left", Items.CHEST);
        }
        wasFull = full;
    }

    /** Rare drops: an item of min-rarity+ whose count went up while no menu was open. */
    private void checkInventory() {
        var inv = mc.player.getInventory();
        Map<String, Integer> counts = new HashMap<>();
        Map<String, ItemStack> sample = new HashMap<>();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (st.isEmpty()) continue;
            String k = st.getHoverName().getString().trim();
            counts.merge(k, st.getCount(), Integer::sum);
            sample.putIfAbsent(k, st);
        }
        boolean menu = mc.gui.screen() != null;
        if (haveBaseline && !menu && rareDrop.get()) {
            for (var e : counts.entrySet()) {
                int before = invCounts.getOrDefault(e.getKey(), 0);
                if (e.getValue() <= before) continue;
                int r = rarity(sample.get(e.getKey()));
                if (r < minRarity.get() || ignored(e.getKey(), sample.get(e.getKey()))) continue;
                int got = e.getValue() - before;
                fire((r >= 0 && r < RARITY.length && !RARITY[r].isEmpty() ? RARITY[r] : "Rarity " + r) + " drop", (got > 1 ? got + "x " : "") + e.getKey(), sample.get(e.getKey()));
            }
        }
        invCounts.clear();
        invCounts.putAll(counts);
        haveBaseline = true;
    }

    /** On the rare-drop-ignore list (by name or hypercube id)? */
    public boolean ignored(String name, ItemStack st) {
        String n = clean(name), id = com.sacdj.reachthrough.ItemIds.id(st);
        for (String s : rareIgnore.get()) {
            String c = clean(s);
            if (c.isEmpty()) continue;
            if (c.equals(n) || (!id.isEmpty() && c.replace(' ', '_').equals(id.toLowerCase(java.util.Locale.ROOT)))) return true;
        }
        return false;
    }

    private static String clean(String s) {
        return s.replaceAll("\\p{Cf}", "").replaceAll("\u00A7.", "").trim().toLowerCase(java.util.Locale.ROOT);
    }

    private static int rarity(ItemStack st) {
        CustomData data = st.get(DataComponents.CUSTOM_DATA);
        if (data == null) return 0;
        return (int) Math.round(data.copyTag().getCompoundOrEmpty("PublicBukkitValues").getDoubleOr("hypercube:rarity", 0));
    }

    private void checkCooldown() {
        ItemStack held = mc.player.getMainHandItem();
        boolean on = !held.isEmpty() && mc.player.getCooldowns().isOnCooldown(held);
        if (on) cooldownItem = held.copy();
        else if (wasOnCooldown && !cooldownItem.isEmpty()) {
            fire("Ready", cooldownItem.getHoverName().getString() + " is off cooldown", cooldownItem);
        }
        wasOnCooldown = on;
    }

    // ---- custom rules

    private enum Source { CHAT, ACTION_BAR, TITLE, SUBTITLE, BOSS_BAR, SIDEBAR }

    @EventHandler
    private void onChat(ReceiveMessageEvent event) {
        if (event.getMessage() != null) checkRules(Source.CHAT, event.getMessage());
    }

    /** From ClientPacketListenerMixin. */
    public static void onTitle(Component text) {
        Alerts a = active();
        if (a != null && text != null) a.checkRules(Source.TITLE, text);
    }

    /** From ClientPacketListenerMixin. */
    public static void onSubtitle(Component text) {
        Alerts a = active();
        if (a != null && text != null) a.checkRules(Source.SUBTITLE, text);
    }

    /** From ClientPacketListenerMixin. */
    public static void onActionBar(Component text) {
        Alerts a = active();
        if (a != null && text != null) a.checkRules(Source.ACTION_BAR, text);
    }

    private static Alerts active() {
        Modules m = Modules.get();
        Alerts a = m == null ? null : m.get(Alerts.class);
        return a != null && a.isActive() ? a : null;
    }

    private boolean anyRule(java.util.function.Predicate<AlertRule> p) {
        for (AlertRule r : alertRules.get()) if (r.enabled && p.test(r)) return true;
        return false;
    }

    /** Boss bar text, checked when a bar appears or its name changes (not every frame it stays up). */
    private final Map<UUID, String> bossSeen = new HashMap<>();

    private void pollBossBars() {
        if (!anyRule(r -> r.watchBossBar)) { bossSeen.clear(); return; }
        var events = ((com.sacdj.reachthrough.mixin.BossHealthOverlayAccessor) mc.gui.hud.getBossOverlay()).reachthrough$events();
        bossSeen.keySet().retainAll(events.keySet());
        for (var e : events.entrySet()) {
            Component name = e.getValue().getName();
            String plain = name.getString();
            if (plain.equals(bossSeen.put(e.getKey(), plain))) continue;
            checkRules(Source.BOSS_BAR, name);
        }
    }

    /** The sidebar (title plus every visible line) as one block, checked when it changes. */
    private String lastSidebar;

    private void pollSidebar() {
        if (!anyRule(r -> r.watchScoreboard)) { lastSidebar = null; return; }
        var board = mc.level.getScoreboard();
        Objective obj = board.getDisplayObjective(DisplaySlot.SIDEBAR);
        if (obj == null) { lastSidebar = null; return; }
        StringBuilder sb = new StringBuilder(obj.getDisplayName().getString());
        for (PlayerScoreEntry entry : board.listPlayerScores(obj)) {
            if (entry.isHidden()) continue;
            PlayerTeam team = board.getPlayersTeam(entry.owner());
            sb.append('\n').append(PlayerTeam.formatNameForTeam(team, entry.ownerName()).getString());
        }
        String text = sb.toString();
        if (text.equals(lastSidebar)) return;
        lastSidebar = text;
        checkRules(Source.SIDEBAR, Component.literal(text));
    }

    private void checkRules(Source source, Component text) {
        String plain = text.getString();
        if (plain.isBlank()) return;
        long now = System.currentTimeMillis();
        for (AlertRule rule : List.copyOf(alertRules.get())) {
            boolean watches = switch (source) {
                case CHAT -> rule.watchChat;
                case ACTION_BAR -> rule.watchActionBar;
                case BOSS_BAR -> rule.watchBossBar;
                case SIDEBAR -> rule.watchScoreboard;
                case TITLE -> rule.titleWatch == AlertRule.TitleWatch.Title || rule.titleWatch == AlertRule.TitleWatch.Both;
                case SUBTITLE -> rule.titleWatch == AlertRule.TitleWatch.Subtitle || rule.titleWatch == AlertRule.TitleWatch.Both;
            };
            if (!watches || rule.coolingDown(now)) continue;
            String msg = rule.match(plain);
            if (msg == null) continue;
            rule.lastTriggeredMs = now;
            // keep the original colours when the alert just repeats the matched text
            Component shown = rule.message.isBlank() && !rule.watchScoreboard ? text : Component.literal(msg);
            dispatch(rule, msg, shown);
        }
    }

    /** "Test this rule" in the rule editor. */
    public static void testRule(AlertRule rule) {
        Modules m = Modules.get();
        Alerts a = m == null ? null : m.get(Alerts.class);
        if (a == null) return;
        String text = rule.message.isBlank() ? (rule.pattern.isBlank() ? "Test" : rule.pattern) : rule.message;
        a.dispatch(rule, text, Component.literal(text));
    }

    private void dispatch(AlertRule rule, String text, Component shown) {
        String title = rule.name.isBlank() ? "Alert" : rule.name;
        if (rule.notifySound) {
            float v = (float) rule.volume;
            switch (rule.soundMode) {
                case Default -> playDefault(v);
                case Registered -> AlertOutput.play(AlertOutput.registered(rule.registeredSound), baseVolume() * v, pitch.get().floatValue());
                case CustomFile -> {
                    if (!AlertOutput.playFile(rule.customSoundPath, baseVolume() * v, pitch.get().floatValue())) playDefault(v);
                }
            }
        }
        if (rule.notifyToast) mc.gui.toastManager().addToast(new MeteorToast.Builder(title).icon(Items.PAPER).text(text).build());
        if (rule.notifySystem) AlertOutput.system(title, text, focusMode.get());
        if (rule.notifyHudText) AlertOutput.hud(shown, rule.hudDuration);
        if (rule.notifyTts) AlertOutput.speak(title + ": " + text);
        if (rule.notifyChat) info("%s: %s", title, text);
    }

    /** The old "where: regex => text" lines become alert rules (regex, toast + sound, like before). */
    private void migrateLegacy() {
        if (legacyRules.get().isEmpty()) return;
        List<AlertRule> list = alertRules.get();
        for (String line : legacyRules.get()) {
            int colon = line.indexOf(':'), arrow = line.lastIndexOf("=>");
            if (colon < 0) continue;
            String where = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            AlertRule r = new AlertRule();
            r.name = "Rule " + (list.size() + 1);
            r.useRegex = true;
            r.pattern = (arrow > colon ? line.substring(colon + 1, arrow) : line.substring(colon + 1)).trim();
            r.message = arrow > colon ? line.substring(arrow + 2).trim() : "";
            r.watchChat = where.equals("chat") || where.equals("any");
            r.watchActionBar = where.equals("actionbar") || where.equals("any");
            r.titleWatch = where.equals("title") || where.equals("any") ? AlertRule.TitleWatch.Title : AlertRule.TitleWatch.Off;
            r.cooldownSeconds = legacyCooldown.get();
            r.notifyChat = chat.get();
            list.add(r);
        }
        legacyRules.set(new ArrayList<>());
        alertRules.onChanged();
    }

    // ---- output

    private float baseVolume() {
        return overrideVolume.get() ? AlertOutput.overrideVolume(overrideAmount.get()) : volume.get().floatValue();
    }

    private void playDefault(float multiplier) {
        float v = baseVolume() * multiplier, p = pitch.get().floatValue();
        if (useCustomFile.get() && AlertOutput.playFile(customFile.get(), v, p)) return;
        AlertOutput.play(AlertOutput.pick(soundEvent.get()), v, p);
    }

    /** The built-in alerts. */
    private void fire(String title, String text, Item icon) { fire(title, text, new net.minecraft.world.item.ItemStack(icon)); }

    /** With the whole stack, so the toast shows the item's resource-pack texture/model. */
    private void fire(String title, String text, net.minecraft.world.item.ItemStack icon) {
        if (sound.get()) playDefault(1);
        if (toast.get()) com.sacdj.reachthrough.ItemToast.show(title, text, icon);
        if (systemNotif.get()) AlertOutput.system(title, text, focusMode.get());
        if (hudText.get()) AlertOutput.hud(Component.literal(title + ": " + text), hudSeconds.get());
        if (tts.get()) AlertOutput.speak(title + ": " + text);
        if (chat.get()) info("%s: %s", title, text);
    }
}
