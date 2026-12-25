package com.sacdj.reachthrough.modules;

import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Processor Bars (part of Item Info: its "Processor Bars" and "Processor Matching" groups): a fake durability bar on items in the Processor that fills up as the job gets closer to done.
 * Progress comes from (1) a time-left line in the item's lore, if the server shows one, and (2) jobs you started:
 * clicking "Confirm Process" records the start time and the Processing Time from its lore.
 */
public final class ProcessorBars {
    public enum BarMode { EachProcess, AllAtOnce }
    public enum ColorMode { RedToGreen, Custom }

    private final Minecraft mc = Minecraft.getInstance();
    private final java.util.function.BooleanSupplier owner;
    private final SettingGroup sgGeneral;
    private final SettingGroup sgMatch;
    private final Setting<Boolean> enabled;

    private final Setting<BarMode> barMode;
    private final Setting<Boolean> summary;
    private final Setting<Boolean> timeText;
    private final Setting<Integer> textBackground;
    private final Setting<Boolean> outputCount;
    private final Setting<ColorMode> colorMode;
    private final Setting<SettingColor> barColor;
    private final Setting<SettingColor> doneColor;
    private final Setting<String> titleRegex;
    private final Setting<String> skipSlots;
    private final Setting<String> jobSlots;
    private final Setting<String> confirmRegex;
    private final Setting<String> totalRegex;
    private final Setting<String> leftRegex;
    private final Setting<String> doneRegex;

    /** Adds its settings to Item Info's; active while Item Info is on and processor-bars is ticked. */
    ProcessorBars(Settings settings, java.util.function.BooleanSupplier owner) {
        this.owner = owner;
        sgGeneral = settings.createGroup("Processor Bars");
        sgMatch = settings.createGroup("Processor Matching");
        enabled = sgGeneral.add(new BoolSetting.Builder()
            .name("processor-bars")
            .description("Durability-style bars on Processor items showing how far each job (or all jobs) is from done.")
            .defaultValue(true)
            .build());
        barMode = sgGeneral.add(new EnumSetting.Builder<BarMode>()
            .name("processor-bar-mode")
            .description("EachProcess = every item's bar shows its own job. AllAtOnce = every bar shows the progress of all jobs together (done when the last one is).")
            .defaultValue(BarMode.EachProcess)
            .build());
        summary = sgGeneral.add(new BoolSetting.Builder()
            .name("processor-summary-bar")
            .description("A wide bar above the Processor with the number of jobs and when all of them are done.")
            .defaultValue(true)
            .build());
        timeText = sgGeneral.add(new BoolSetting.Builder()
            .name("processor-time-left")
            .description("Small time-left text on the item (e.g. 1:20), or ✔ when done.")
            .defaultValue(false)
            .build());
        textBackground = sgGeneral.add(new meteordevelopment.meteorclient.settings.IntSetting.Builder()
            .name("processor-text-background")
            .description("A dark background behind the small time-left and \u2192N text on Processor items, so it reads over the item. How dark: 0 = none, 255 = solid black.")
            .defaultValue(120)
            .range(0, 255)
            .sliderRange(0, 255)
            .build());
        outputCount = sgGeneral.add(new BoolSetting.Builder()
            .name("processor-output-count")
            .description("How many items come out (5 inputs = 1 output; extras are returned): \u2192N on each running job and on the Confirm Process button.")
            .defaultValue(true)
            .build());
        colorMode = sgGeneral.add(new EnumSetting.Builder<ColorMode>()
            .name("processor-bar-colors")
            .description("RedToGreen = like a durability bar (green when done). Custom = the colours below.")
            .defaultValue(ColorMode.RedToGreen)
            .build());
        barColor = sgGeneral.add(new ColorSetting.Builder()
            .name("processor-bar-color")
            .defaultValue(new SettingColor(90, 200, 255, 255))
            .visible(() -> colorMode.get() == ColorMode.Custom)
            .build());
        doneColor = sgGeneral.add(new ColorSetting.Builder()
            .name("processor-done-color")
            .defaultValue(new SettingColor(80, 255, 80, 255))
            .visible(() -> colorMode.get() == ColorMode.Custom)
            .build());
        skipSlots = sgMatch.add(new StringSetting.Builder()
            .name("processor-skip-slots")
            .description("Menu slots that never get a bar: the finished-items area at the bottom of the Processor. Comma-separated numbers or ranges (0 = top-left), e.g. 36-53.")
            .defaultValue("36-53")
            .build());
        jobSlots = sgMatch.add(new StringSetting.Builder()
            .name("processor-job-slots")
            .description("Menu slots that show jobs (top row). With the finished area, used to forget jobs that are gone from the menu (collected).")
            .defaultValue("1-7")
            .build());
        titleRegex = sgMatch.add(new StringSetting.Builder()
            .name("processor-title-regex")
            .defaultValue("(?i)processor")
            .build());
        confirmRegex = sgMatch.add(new StringSetting.Builder()
            .name("confirm-name-regex")
            .description("Name of the button that starts a job. Its lore must hold the total time (total-time-regex).")
            .defaultValue("(?i)confirm process")
            .build());
        totalRegex = sgMatch.add(new StringSetting.Builder()
            .name("total-time-regex")
            .description("Lore line with a job's total time; group 1 = the time (0:00:01:40, 1:40 or 1m 40s).")
            .defaultValue("(?i)(?:processing|total) time\\W*((?:\\d+:)*\\d+|(?:\\d+\\s*[dhms]\\s*)+)")
            .build());
        leftRegex = sgMatch.add(new StringSetting.Builder()
            .name("time-left-regex")
            .description("Lore line with the time left of a running job; group 1 = the time.")
            .defaultValue("(?i)(?:time left|remaining|ready in|finishes in|done in|ends in|completes in)\\W*((?:\\d+:)*\\d+|(?:\\d+\\s*[dhms]\\s*)+)")
            .build());
        doneRegex = sgMatch.add(new StringSetting.Builder()
            .name("done-regex")
            .description("Lore line that means the job is finished (full bar).")
            .defaultValue("(?i)\\b(?:ready to collect|click to collect|completed?|finished)\\b")
            .build());
    }

    private boolean isActive() { return enabled.get() && owner.getAsBoolean(); }

    // ------------------------------------------------------------------ jobs

    /** A job you started: item name (lower case), start / end time in ms, the slot it was put in. */
    /** unsure: started before a museum Upgrades reset (processing speed changed), not yet re-read from the menu. */
    /** outputs: how many items it gives (inputs / 5), 0 = not known (jobs saved by older versions). */
    private record Job(String name, String display, long start, long end, int inputSlot, boolean unsure, int outputs) {
        Job(String name, String display, long start, long end, int inputSlot, boolean unsure) { this(name, display, start, end, inputSlot, unsure, 0); }

        Job with(long start, long end, boolean unsure) { return new Job(name, display, start, end, inputSlot, unsure, outputs); }

        double progress(long now) { return end <= start ? 1 : Mth.clamp((now - start) / (double) (end - start), 0, 1); }
    }

    private final List<Job> jobs = new ArrayList<>();
    /** Lore-timer jobs seen in the menu: key (slot:name) -> {first seen ms, total ms}. */
    private final java.util.Map<String, long[]> seen = new java.util.HashMap<>();

    /** The slot whose item is being drawn (set by the container screen around extractSlot). */
    public static Slot drawingSlot;

    private static ProcessorBars get() {
        Modules m = Modules.get();
        ItemInfo ii = m == null ? null : m.get(ItemInfo.class);
        return ii == null ? null : ii.processorBars;
    }

    private static Pattern compile(String regex) {
        if (regex == null || regex.isBlank()) return null;
        try { return Pattern.compile(regex); } catch (PatternSyntaxException e) { return null; }
    }

    /** "0:00:01:40" (d:h:m:s from the right), "1:40", "1m 40s", "2h" -> milliseconds; -1 if unreadable. */
    static long parseTime(String s) {
        s = s.trim();
        try {
            if (s.contains(":") || s.matches("\\d+")) {
                String[] p = s.split(":");
                long[] mul = {1, 60, 3600, 86400};
                long sec = 0;
                for (int i = 0; i < p.length && i < 4; i++) sec += Long.parseLong(p[p.length - 1 - i].trim()) * mul[i];
                return sec * 1000;
            }
            Matcher m = Pattern.compile("(\\d+)\\s*([dhms])").matcher(s.toLowerCase(Locale.ROOT));
            long sec = 0;
            boolean any = false;
            while (m.find()) {
                any = true;
                long v = Long.parseLong(m.group(1));
                sec += switch (m.group(2).charAt(0)) { case 'd' -> v * 86400; case 'h' -> v * 3600; case 'm' -> v * 60; default -> v; };
            }
            return any ? sec * 1000 : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static List<String> lore(ItemStack st) {
        List<String> out = new ArrayList<>();
        ItemLore l = st.get(DataComponents.LORE);
        if (l != null) for (Component c : l.lines()) out.add(c.getString());
        return out;
    }

    private static long findTime(ItemStack st, Pattern p) {
        if (p == null) return -1;
        for (String line : lore(st)) {
            Matcher m = p.matcher(line);
            if (m.find() && m.groupCount() >= 1 && m.group(1) != null) {
                long t = parseTime(m.group(1));
                if (t >= 0) return t;
            }
        }
        return -1;
    }

    private static boolean anyLore(ItemStack st, Pattern p) {
        if (p == null) return false;
        for (String line : lore(st)) if (p.matcher(line).find()) return true;
        return false;
    }

    /** Items a job gives: the Confirm button's hypercube:confirm-stack (else the input's count) / 5. */
    private static int outputsOf(ItemStack confirm, ItemStack input) {
        double stack = 0;
        var data = confirm.get(DataComponents.CUSTOM_DATA);
        if (data != null) stack = data.copyTag().getCompoundOrEmpty("PublicBukkitValues").getDoubleOr("hypercube:confirm-stack", 0);
        if (stack <= 0 && input != null) stack = input.getCount();
        return (int) (stack / 5);
    }

    /** →N: top right on its own; under the time-left text (left, second line) when that's shown, so they don't overlap. */
    private static void drawOutputs(GuiGraphicsExtractor g, Font font, int n, int x, int y, boolean underTime) {
        String s = "\u2192" + n;
        g.pose().pushMatrix();
        if (underTime) g.pose().translate(x + 1, y + 1 + font.lineHeight * 0.5f + 0.5f);
        else g.pose().translate(x + 16 - font.width(s) * 0.5f, y + 1);
        g.pose().scale(0.5f, 0.5f);
        backdrop(g, font, s);
        g.text(font, s, 0, 0, 0xFF7CFF8A, true);
        g.pose().popMatrix();
    }

    /** processor-text-background: a dark box behind small text (drawn in the text's own scaled space). */
    private static void backdrop(GuiGraphicsExtractor g, Font font, String s) {
        ProcessorBars pb = get();
        int a = pb == null ? 0 : pb.textBackground.get();
        if (a <= 0) return;
        g.fill(-1, -1, font.width(s) + 1, font.lineHeight - 1, a << 24);
    }

    private static String key(ItemStack st) {
        return st.getHoverName().getString().trim().toLowerCase(Locale.ROOT);
    }

    /** Slot list settings ("36-53", "1-7, 9"), parsed once per value. */
    private final java.util.Map<String, java.util.BitSet> slotSets = new java.util.HashMap<>();

    private boolean inSlots(Setting<String> setting, int slot) {
        java.util.BitSet set = slotSets.computeIfAbsent(setting.get(), v -> {
            java.util.BitSet b = new java.util.BitSet();
            for (String part : v.split(",")) {
                String[] r = part.trim().split("-");
                try {
                    int lo = Integer.parseInt(r[0].trim()), hi = r.length > 1 ? Integer.parseInt(r[1].trim()) : lo;
                    if (lo >= 0 && hi >= lo && hi < 1000) b.set(lo, hi + 1);
                } catch (NumberFormatException ignored) {}
            }
            return b;
        });
        return slot >= 0 && set.get(slot);
    }

    /** Slots in the finished area (processor-skip-slots): never a bar there. */
    private boolean skipped(int slot) { return inSlots(skipSlots, slot); }

    /** For Processor Outputs: a slot in the finished-items area (finished products there aren't jobs). */
    public static boolean finishedSlot(int slot) {
        ProcessorBars pb = get();
        return pb != null && pb.skipped(slot);
    }

    // ------------------------------------------------------------------ forget jobs that left the menu

    private Object reconcileScreen;
    private long screenOpenedAt, mismatchSince;

    /**
     * Jobs the menu shows: one per item in the job slots, plus one per finished output in the finished area
     * (5 inputs make 1 output, so outputs that stacked count once each). Blank panes, LOCKED and page buttons don't count.
     */
    private int jobsInMenu(AbstractContainerScreen<?> scr) {
        var pinv = mc.player.getInventory();
        int n = 0;
        for (Slot sl : scr.getMenu().slots) {
            if (sl.container == pinv || !sl.hasItem()) continue;
            boolean job = inSlots(jobSlots, sl.index), done = skipped(sl.index);
            if (!job && !done) continue;
            ItemStack st = sl.getItem();
            String name = st.getHoverName().getString().trim();
            if (name.isEmpty() || name.matches("(?i).*\\b(locked|page)\\b.*")) continue;
            var td = st.get(DataComponents.TOOLTIP_DISPLAY);
            if (td != null && td.hideTooltip()) continue;
            n += job ? 1 : st.getCount();
        }
        return n;
    }

    /** While the Processor is open: if it shows fewer jobs than we remember (for 0.5 s), forget finished ones. */
    private void reconcile() {
        if (!(mc.gui.screen() instanceof AbstractContainerScreen<?> scr) || mc.player == null) return;
        long now = System.currentTimeMillis();
        if (scr != reconcileScreen) {
            reconcileScreen = scr;
            screenOpenedAt = now;
            mismatchSince = 0;
        }
        if (now - screenOpenedAt < 400 || jobs.isEmpty()) return; // let the server fill the menu first
        int shown = jobsInMenu(scr);
        if (shown >= jobs.size()) { mismatchSince = 0; return; }
        if (mismatchSince == 0) { mismatchSince = now; return; }
        if (now - mismatchSince < 500) return;
        mismatchSince = 0;
        // Collected ones are finished ones: drop those, earliest-finished first, down to what the menu shows.
        // A running job is never dropped (where the menu shows one isn't known for sure yet).
        List<Job> done = new ArrayList<>(jobs.stream().filter(j -> j.end <= now).toList());
        done.sort(java.util.Comparator.comparingLong(Job::end));
        boolean changed = false;
        for (Job j : done) {
            if (jobs.size() <= shown) break;
            jobs.remove(j);
            changed = true;
        }
        if (changed) saveJobs();
    }

    private boolean inProcessor() {
        Pattern p = compile(titleRegex.get());
        return p != null && mc.gui.screen() instanceof AbstractContainerScreen<?> s && p.matcher(s.getTitle().getString()).find();
    }

    /** Called when a slot is clicked in a container screen: a Confirm Process click starts a job. */
    public static void onSlotClicked(AbstractContainerScreen<?> scr, Slot slot) {
        ProcessorBars pb = get();
        if (pb == null || !pb.isActive() || slot == null || !slot.hasItem()) return;
        if (RESET.matcher(slot.getItem().getHoverName().getString().trim()).matches()) { pb.upgradesReset(); return; }
        if (pb.onCancelClick(scr, slot)) return;
        if (!pb.inProcessor()) return;
        // a running job clicked (that's how a cancel starts): remember which
        if (pb.inSlots(pb.jobSlots, slot.index) && slot.container != pb.mc.player.getInventory()) {
            pb.clickedJob = key(slot.getItem());
            pb.clickedJobExact = pb.jobFor(slot, slot.getItem());
            pb.clickedJobAt = System.currentTimeMillis();
        }
        Pattern confirm = compile(pb.confirmRegex.get());
        if (confirm == null || !confirm.matcher(slot.getItem().getHoverName().getString()).find()) return;
        long total = findTime(slot.getItem(), compile(pb.totalRegex.get()));
        if (total <= 0) return;
        // The input: the non-player item nearest the confirm button that isn't a pane / button.
        var pinv = pb.mc.player.getInventory();
        Slot input = null;
        double best = Double.MAX_VALUE;
        for (Slot s : scr.getMenu().slots) {
            if (s == slot || s.container == pinv || !s.hasItem() || s.getItem().getHoverName().getString().isBlank()) continue;
            if (!lore(s.getItem()).stream().anyMatch(l -> l.contains("ᴘʀᴏᴄᴇꜱꜱᴀʙʟᴇ"))) continue; // ᴘʀᴏᴄᴇꜱꜱᴀʙʟᴇ
            double d = Math.hypot(s.x - slot.x, s.y - slot.y);
            if (d < best) { best = d; input = s; }
        }
        if (input == null) return;
        long now = System.currentTimeMillis();
        pb.loadJobs();
        int outs = outputsOf(slot.getItem(), input.getItem());
        pb.jobs.add(new Job(key(input.getItem()), input.getItem().getHoverName().getString().trim(), now, now + total, input.index, false, outs));
        pb.saveJobs();
    }

    // ------------------------------------------------------------------ museum Upgrades reset
    // Museum -> Upgrades -> "Reset Upgrades" refunds every point, so Professional Processing (faster processing) is gone:
    // running jobs' times are only estimates until the Processor menu shows them again.

    private static final Pattern RESET = Pattern.compile("(?i)reset upgrades");

    private void upgradesReset() {
        loadJobs();
        long now = System.currentTimeMillis();
        boolean any = false;
        for (int i = 0; i < jobs.size(); i++) {
            Job j = jobs.get(i);
            if (j.end > now && !j.unsure) { jobs.set(i, j.with(j.start, j.end, true)); any = true; }
        }
        if (!any) return;
        saveJobs();
        ItemInfo ii = Modules.get().get(ItemInfo.class);
        if (ii != null) com.sacdj.reachthrough.Notices.info(ii, "Upgrades reset: Processor times are estimates until you open the Processor.");
    }

    /**
     * The job a Processor slot shows. Jobs are matched by item name; with several jobs of the same item, the first
     * slot holding it gets the earliest-started job, the second the next, and so on (jobs fill the slots in the order
     * they're started). Before, every slot of that item got the first job.
     */
    private Job jobFor(Slot slot, ItemStack st) {
        String k = key(st);
        List<Job> same = new ArrayList<>();
        for (Job j : jobs) if (j.name.equals(k) && slot.index != j.inputSlot) same.add(j);
        if (same.size() <= 1) return same.isEmpty() ? null : same.get(0);
        same.sort(java.util.Comparator.comparingLong(Job::start));
        int idx = 0, shown = 0;
        boolean before = true;
        if (mc.player != null && mc.gui.screen() instanceof AbstractContainerScreen<?> scr) {
            var pinv = mc.player.getInventory();
            for (Slot s : scr.getMenu().slots) {
                if (s == slot) before = false;
                if (s.container != pinv && s.hasItem() && inSlots(jobSlots, s.index) && key(s.getItem()).equals(k)) {
                    shown++;
                    if (before) idx++;
                }
            }
        }
        // A finished job whose slot now shows something else (its output) isn't one of these slots any more:
        // drop finished jobs, oldest first, until there are as many jobs as slots, so the next job doesn't take its place.
        long now = System.currentTimeMillis();
        for (int i = 0; i < same.size() && same.size() > Math.max(1, shown); ) {
            if (same.get(i).end <= now) same.remove(i);
            else i++;
        }
        return same.get(Math.min(idx, same.size() - 1));
    }

    /** The menu shows a job's time left: use it (fixes the times after an Upgrades reset). */
    private void syncJob(Slot slot, ItemStack st, long left, long now) {
        Job j = jobFor(slot, st);
        if (j == null || j.end <= now) return;
        long end = now + left;
        if (!j.unsure && Math.abs(j.end - end) < 3000) return;
        for (int i = 0; i < jobs.size(); i++) {
            if (jobs.get(i) != j) continue;
            jobs.set(i, j.with(Math.min(j.start, end - 1), end, false));
            saveJobs();
            return;
        }
    }

    // ------------------------------------------------------------------ cancelling a job
    // Processor -> click a running job -> "Menu" -> "Cancel Processing Slot N" (Confirm / Close). DF says nothing in chat.

    private static final Pattern CANCEL_TITLE = Pattern.compile("(?i)cancel\\s+processing\\s+slot\\s*(\\d+)");
    private String clickedJob;
    private Job clickedJobExact;
    private long clickedJobAt;

    /** A click in a "Cancel Processing Slot N" menu: Confirm drops that job. True = it was that menu. */
    private boolean onCancelClick(AbstractContainerScreen<?> scr, Slot slot) {
        Matcher m = CANCEL_TITLE.matcher(scr.getTitle().getString().replaceAll("\\p{Cf}", ""));
        if (!m.find()) return false;
        if (slot.container == mc.player.getInventory() || !slot.getItem().getHoverName().getString().strip().equalsIgnoreCase("confirm")) return true;
        loadJobs();
        long now = System.currentTimeMillis();
        List<Job> running = new ArrayList<>(jobs.stream().filter(j -> j.end > now).toList());
        running.sort(java.util.Comparator.comparingLong(Job::start));
        Job gone = null;
        // the job you clicked in the Processor just before (that slot's own job, else the newest of that name), else the slot number's job (jobs fill slots in order)
        if (clickedJob != null && now - clickedJobAt < 120_000) {
            if (clickedJobExact != null && running.contains(clickedJobExact)) gone = clickedJobExact;
            else for (Job j : running) if (j.name.equals(clickedJob)) gone = j;
        }
        int n = Integer.parseInt(m.group(1));
        if (gone == null && n >= 1 && n <= running.size()) gone = running.get(n - 1);
        clickedJob = null;
        clickedJobExact = null;
        if (gone == null) return true;
        jobs.remove(gone);
        saveJobs();
        org.slf4j.LoggerFactory.getLogger("Mining Master").info("Processor: job {} (slot {}) cancelled", gone.display, n);
        ItemInfo ii = Modules.get().get(ItemInfo.class);
        if (ii != null) ii.info("Processor: %s cancelled.", gone.display);
        return true;
    }

    /** Progress 0..1 of the job this item shows, or -1 if it isn't a job. */
    private double progressOf(Slot slot, ItemStack st, long now) {
        if (anyLore(st, compile(doneRegex.get()))) return 1;
        long left = findTime(st, compile(leftRegex.get()));
        if (left >= 0) {
            syncJob(slot, st, left, now);
            long total = findTime(st, compile(totalRegex.get()));
            String k = slot.index + ":" + key(st);
            long[] s = seen.computeIfAbsent(k, x -> new long[] {now, left});
            if (total <= 0) {
                // No total on the item: a job we started with this name, else the most time left we've seen.
                Job j = jobFor(slot, st);
                if (j != null) total = j.end - j.start;
                if (total <= 0) total = s[1] = Math.max(s[1], left);
            }
            return total <= 0 ? 1 : Mth.clamp(1 - left / (double) total, 0, 1);
        }
        // No timer in the lore: match a job we started by name (never the input slot itself).
        Job j = jobFor(slot, st);
        return j != null ? j.progress(now) : -1;
    }

    private double allProgress(long now) {
        if (jobs.isEmpty()) return -1;
        long start = Long.MAX_VALUE, end = 0;
        for (Job j : jobs) { start = Math.min(start, j.start); end = Math.max(end, j.end); }
        return end <= start ? 1 : Mth.clamp((now - start) / (double) (end - start), 0, 1);
    }

    private int color(double p) {
        if (colorMode.get() == ColorMode.Custom) return (p >= 1 ? doneColor.get() : barColor.get()).getPacked();
        return 0xFF000000 | Mth.hsvToRgb((float) (p / 3.0), 1f, 1f);
    }

    public static String fmt(long ms) {
        long s = Math.max(0, (ms + 999) / 1000);
        long h = s / 3600, m = s / 60 % 60, sec = s % 60;
        return h > 0 ? String.format(Locale.ROOT, "%d:%02d:%02d", h, m, sec) : String.format(Locale.ROOT, "%d:%02d", m, sec);
    }

    // ------------------------------------------------------------------ drawing

    /** After an item's decorations (count, vanilla bar) are drawn in a container slot. */
    public static void drawOnItem(GuiGraphicsExtractor g, Font font, ItemStack stack, int x, int y) {
        Slot slot = drawingSlot;
        if (slot == null || stack.isEmpty() || slot.getItem() != stack) return;
        ProcessorBars pb = get();
        if (pb == null || !pb.isActive() || pb.mc.player == null || slot.container == pb.mc.player.getInventory() || !pb.inProcessor()) return;
        if (pb.skipped(slot.index)) return; // finished items: no bar
        pb.loadJobs();
        pb.pruneSeenDone();
        long now = System.currentTimeMillis();
        if (pb.outputCount.get()) {
            Pattern confirm = compile(pb.confirmRegex.get());
            if (confirm != null && confirm.matcher(stack.getHoverName().getString()).find()) {
                int n = outputsOf(stack, null);
                if (n > 0) drawOutputs(g, font, n, x, y, false);
                return;
            }
        }
        double p = pb.progressOf(slot, stack, now);
        if (p < 0) return;
        if (pb.outputCount.get()) {
            Job oj = pb.jobFor(slot, stack);
            if (oj != null && oj.outputs > 0) drawOutputs(g, font, oj.outputs, x, y, pb.timeText.get());
        }
        if (pb.barMode.get() == BarMode.AllAtOnce) {
            double all = pb.allProgress(now);
            if (all >= 0) p = all;
        }
        int w = (int) Math.round(13 * p);
        g.fill(x + 2, y + 13, x + 15, y + 15, 0xFF000000);
        g.fill(x + 2, y + 13, x + 2 + w, y + 14, pb.color(p));
        if (pb.timeText.get()) {
            String t;
            if (p >= 1) t = "✔";
            else {
                Job j = pb.jobFor(slot, stack);
                long left = findTime(stack, compile(pb.leftRegex.get()));
                if (left < 0 && j != null) left = (pb.barMode.get() == BarMode.AllAtOnce ? pb.lastEnd() : j.end) - now;
                if (left < 0) return;
                t = fmt(left);
            }
            g.pose().pushMatrix();
            g.pose().translate(x + 1, y + 1);
            g.pose().scale(0.5f, 0.5f);
            backdrop(g, font, t);
            g.text(font, t, 0, 0, 0xFFFFFFFF, true);
            g.pose().popMatrix();
        }
    }

    private long lastEnd() {
        long end = 0;
        for (Job j : jobs) end = Math.max(end, j.end);
        return end;
    }

    /** Above the Processor menu: all jobs together. */
    public static void drawSummary(GuiGraphicsExtractor g, Font font, int imageWidth) {
        ProcessorBars pb = get();
        if (pb == null || !pb.isActive() || !pb.inProcessor()) return;
        pb.loadJobs();
        pb.pruneSeenDone();
        pb.reconcile();
        pb.countSlots();
        if (!pb.summary.get()) return;
        long now = System.currentTimeMillis();
        if (pb.jobs.isEmpty()) return;
        double p = pb.allProgress(now);
        long running = pb.jobs.stream().filter(j -> j.end > now).count();
        String text = running == 0 ? pb.jobs.size() + " job" + (pb.jobs.size() == 1 ? "" : "s") + " ✔ all done"
            : running + " job" + (running == 1 ? "" : "s") + " running · all done in " + fmt(pb.lastEnd() - now);
        int tw = font.width(text);
        int y = com.sacdj.reachthrough.MenuStack.above(font.lineHeight + 7) + 2; // above the search bar and the menu total
        g.fill(0, y - 2, imageWidth, y + font.lineHeight + 5, 0xB0000000);
        g.text(font, text, (imageWidth - tw) / 2, y, 0xFFFFFFFF, true);
        g.fill(3, y + font.lineHeight + 1, imageWidth - 3, y + font.lineHeight + 3, 0xFF000000);
        g.fill(3, y + font.lineHeight + 1, 3 + (int) Math.round((imageWidth - 6) * p), y + font.lineHeight + 2, pb.color(p));
    }

    /** Item Info was turned off. */
    void onDeactivate() {
        seen.clear();
    }

    /** Jobs from a different server shouldn't carry over. */
    public void clearJobs() {
        jobs.clear();
        seen.clear();
        saveJobs();
    }

    // ------------------------------------------------------------------ last seen jobs (HUD) + saving

    /** While you look at the Processor: forget jobs that finished 10+ min ago (collected by now). */
    private void pruneSeenDone() {
        long now = System.currentTimeMillis();
        if (jobs.removeIf(j -> now - j.end > 10 * 60_000)) saveJobs();
    }

    /** One job for the HUD: its item name, progress 0..1 and ms left (0 = done). */
    /** outputs: items it gives, 0 = not known. */
    public record JobView(String name, double progress, long left, boolean unsure, int outputs) {
        public JobView(String name, double progress, long left, boolean unsure) { this(name, progress, left, unsure, 0); }
    }

    /** Whether any running job's time is a guess since a museum Upgrades reset. */
    public static boolean timesUnsure() {
        ProcessorBars pb = get();
        if (pb == null) return false;
        pb.loadJobs();
        long now = System.currentTimeMillis();
        return pb.jobs.stream().anyMatch(j -> j.unsure && j.end > now);
    }

    /** The jobs as last seen, oldest first; also when the Processor is closed or after a restart. */
    public static List<JobView> lastSeen() {
        ProcessorBars pb = get();
        if (pb == null) return List.of();
        pb.loadJobs();
        long now = System.currentTimeMillis();
        List<JobView> out = new ArrayList<>();
        for (Job j : pb.jobs) out.add(new JobView(j.display, j.progress(now), Math.max(0, j.end - now), j.unsure && j.end > now, j.outputs));
        return out;
    }

    /** All jobs together: progress 0..1 and ms until the last one is done; null if there are none. */
    public static JobView allJobs() {
        ProcessorBars pb = get();
        if (pb == null) return null;
        pb.loadJobs();
        long now = System.currentTimeMillis();
        double p = pb.allProgress(now);
        return p < 0 ? null : new JobView("all", p, Math.max(0, pb.lastEnd() - now), pb.jobs.stream().anyMatch(j -> j.unsure && j.end > now));
    }

    // ------------------------------------------------------------------ slots per account

    private static final java.nio.file.Path SLOTS_FILE = net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir()
        .resolve("mining-master").resolve("processor-slots.properties");
    private java.util.Properties slots;
    private long slotsCheckedAt;

    private java.util.Properties slots() {
        if (slots == null) {
            slots = new java.util.Properties();
            try {
                if (java.nio.file.Files.exists(SLOTS_FILE)) try (var in = java.nio.file.Files.newBufferedReader(SLOTS_FILE)) { slots.load(in); }
            } catch (Exception ignored) {}
        }
        return slots;
    }

    private String account() {
        return mc.getUser() == null || mc.getUser().getProfileId() == null ? "unknown" : mc.getUser().getProfileId().toString();
    }

    /**
     * In the Processor: count the unlocked job slots in the top row (job-slots). A free slot is a light grey pane, a
     * running job shows its item, LOCKED ones are red panes, the ends are grey border panes. Slots only ever get
     * unlocked, so the highest count seen is kept per Minecraft account.
     */
    private void countSlots() {
        if (!(mc.gui.screen() instanceof AbstractContainerScreen<?> scr) || mc.player == null) return;
        long now = System.currentTimeMillis();
        if (now - screenOpenedAt < 600 || now - slotsCheckedAt < 1000) return;
        slotsCheckedAt = now;
        var pinv = mc.player.getInventory();
        int unlocked = 0;
        for (Slot sl : scr.getMenu().slots) {
            if (sl.container == pinv || !sl.hasItem() || !inSlots(jobSlots, sl.index)) continue;
            ItemStack st = sl.getItem();
            String name = st.getHoverName().getString().trim();
            if (name.matches("(?i).*\\blocked\\b.*")) continue;
            String id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(st.getItem()).getPath();
            if (id.equals("light_gray_stained_glass_pane")) { unlocked++; continue; } // free slot
            if (id.endsWith("stained_glass_pane")) continue; // border / filler
            unlocked++; // a running job
        }
        if (unlocked <= 0) return;
        String acc = account();
        int before = intOr(slots().getProperty(acc), 0);
        if (unlocked <= before) return;
        slots().setProperty(acc, Integer.toString(unlocked));
        try {
            java.nio.file.Files.createDirectories(SLOTS_FILE.getParent());
            try (var w = java.nio.file.Files.newBufferedWriter(SLOTS_FILE)) { slots().store(w, "Processor slots unlocked, per Minecraft account (UUID); only ever goes up"); }
        } catch (Exception ignored) {}
    }

    private static int intOr(String s, int def) {
        try { return s == null ? def : Integer.parseInt(s.trim()); } catch (NumberFormatException e) { return def; }
    }

    /** Processor slots this account has unlocked, or -1 if the Processor hasn't been opened on it yet. */
    public static int slotCount() {
        ProcessorBars pb = get();
        if (pb == null) return -1;
        return intOr(pb.slots().getProperty(pb.account()), -1);
    }

    /** Jobs still running. */
    public static int running() {
        ProcessorBars pb = get();
        if (pb == null) return 0;
        pb.loadJobs();
        long now = System.currentTimeMillis();
        return (int) pb.jobs.stream().filter(j -> j.end > now).count();
    }

    /** Free Processor slots right now, or -1 if the slot count isn't known yet. */
    public static int freeSlots() {
        int n = slotCount();
        return n < 0 ? -1 : Math.max(0, n - running());
    }

    /** The Processor menu (by processor-title-regex), whether or not the bars are on. */
    public static boolean isProcessorMenu(net.minecraft.client.gui.screens.Screen scr) {
        ProcessorBars pb = get();
        Pattern p = compile(pb != null ? pb.titleRegex.get() : "(?i)processor");
        return p != null && scr != null && p.matcher(scr.getTitle().getString()).find();
    }

    public static boolean enabled() {
        ProcessorBars pb = get();
        return pb != null && pb.isActive();
    }

    private static final java.nio.file.Path FILE = net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir()
        .resolve("mining-master").resolve("processor-jobs.txt");
    private boolean loaded;

    private void loadJobs() {
        if (loaded) return;
        loaded = true;
        try {
            if (!java.nio.file.Files.exists(FILE)) return;
            for (String line : java.nio.file.Files.readAllLines(FILE)) {
                String[] f = line.split("\t", 7); // start, end, slot, key, display[, unsure[, outputs]]
                if (f.length < 5) continue;
                int outs = 0;
                try { if (f.length > 6) outs = Integer.parseInt(f[6].trim()); } catch (NumberFormatException ignored) {}
                jobs.add(new Job(f[3], f[4], Long.parseLong(f[0]), Long.parseLong(f[1]), Integer.parseInt(f[2]), f.length > 5 && f[5].trim().equals("1"), outs));
            }
        } catch (Exception ignored) {}
    }

    private void saveJobs() {
        StringBuilder sb = new StringBuilder();
        for (Job j : jobs) sb.append(j.start).append('\t').append(j.end).append('\t').append(j.inputSlot).append('\t')
            .append(j.name.replace('\t', ' ')).append('\t').append(j.display.replace('\t', ' ')).append('\t').append(j.unsure ? "1" : "0").append('\t').append(j.outputs).append('\n');
        try {
            java.nio.file.Files.createDirectories(FILE.getParent());
            java.nio.file.Files.writeString(FILE, sb.toString());
        } catch (Exception ignored) {}
    }
}
