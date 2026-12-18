package com.sacdj.reachthrough.alerts;

import net.minecraft.nbt.CompoundTag;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * One Alerts rule: watch the sources you pick for text matching a pattern, then fire the notifications you pick.
 * A plain object edited from {@link AlertRuleEditScreen}, saved by {@link AlertRuleListSetting}.
 */
public class AlertRule {
    public enum TitleWatch { Off, Title, Subtitle, Both }
    public enum SoundMode { Default, Registered, CustomFile }

    public String name = "Rule";
    public boolean enabled = true;

    // Sources
    public boolean watchChat = true;
    public boolean watchActionBar = false;
    public boolean watchBossBar = false;
    public boolean watchScoreboard = false;
    public TitleWatch titleWatch = TitleWatch.Off;

    // Match
    public String pattern = "";
    public boolean useRegex = false;
    /** What the notification says. Empty = the matched text. With regex on, $1, $2... are the pattern's groups. */
    public String message = "";

    // Notify with
    public boolean notifySound = true;
    public boolean notifyToast = true;
    public boolean notifySystem = false;
    public boolean notifyHudText = false;
    public boolean notifyTts = false;
    public boolean notifyChat = false;
    public double hudDuration = 4.0;

    /** Seconds the rule stays silent after firing, even on identical repeat text. */
    public double cooldownSeconds = 2.0;
    public transient long lastTriggeredMs;

    // Sound
    public SoundMode soundMode = SoundMode.Default;
    public String registeredSound = "";
    public String customSoundPath = "";
    public double volume = 1.0;

    private transient Pattern compiled;
    private transient String compiledSource;

    /** The notification text if this rule matches {@code text}, else null. */
    public String match(String text) {
        if (!enabled || pattern.isEmpty() || text == null || text.isBlank()) return null;
        if (!useRegex) {
            if (!text.toLowerCase(Locale.ROOT).contains(pattern.toLowerCase(Locale.ROOT))) return null;
            return message.isBlank() ? text.strip() : message;
        }
        if (compiled == null || !pattern.equals(compiledSource)) {
            compiledSource = pattern;
            try {
                compiled = Pattern.compile(pattern);
            } catch (PatternSyntaxException e) {
                compiled = null;
            }
        }
        if (compiled == null) return null;
        Matcher m = compiled.matcher(text);
        if (!m.find()) return null;
        if (message.isBlank()) return text.strip();
        String out = message;
        for (int g = m.groupCount(); g >= 1; g--) out = out.replace("$" + g, m.group(g) == null ? "" : m.group(g));
        return out;
    }

    public boolean badRegex() {
        if (!useRegex || pattern.isEmpty()) return false;
        try {
            Pattern.compile(pattern);
            return false;
        } catch (PatternSyntaxException e) {
            return true;
        }
    }

    public boolean coolingDown(long now) {
        return now - lastTriggeredMs < cooldownSeconds * 1000;
    }

    public String sources() {
        StringBuilder sb = new StringBuilder();
        if (watchChat) sb.append("Chat ");
        if (watchActionBar) sb.append("ActionBar ");
        if (watchBossBar) sb.append("BossBar ");
        if (watchScoreboard) sb.append("Sidebar ");
        if (titleWatch != TitleWatch.Off) sb.append(titleWatch == TitleWatch.Both ? "Title+Subtitle " : titleWatch + " ");
        return sb.isEmpty() ? "(no sources)" : sb.toString().strip();
    }

    public CompoundTag toTag() {
        CompoundTag t = new CompoundTag();
        t.putString("name", name);
        t.putBoolean("enabled", enabled);
        t.putBoolean("watchChat", watchChat);
        t.putBoolean("watchActionBar", watchActionBar);
        t.putBoolean("watchBossBar", watchBossBar);
        t.putBoolean("watchScoreboard", watchScoreboard);
        t.putString("titleWatch", titleWatch.name());
        t.putString("pattern", pattern);
        t.putBoolean("useRegex", useRegex);
        t.putString("message", message);
        t.putBoolean("notifySound", notifySound);
        t.putBoolean("notifyToast", notifyToast);
        t.putBoolean("notifySystem", notifySystem);
        t.putBoolean("notifyHudText", notifyHudText);
        t.putBoolean("notifyTts", notifyTts);
        t.putBoolean("notifyChat", notifyChat);
        t.putDouble("hudDuration", hudDuration);
        t.putDouble("cooldownSeconds", cooldownSeconds);
        t.putString("soundMode", soundMode.name());
        t.putString("registeredSound", registeredSound);
        t.putString("customSoundPath", customSoundPath);
        t.putDouble("volume", volume);
        return t;
    }

    public static AlertRule fromTag(CompoundTag t) {
        AlertRule r = new AlertRule();
        r.name = t.getStringOr("name", "Rule");
        r.enabled = t.getBooleanOr("enabled", true);
        r.watchChat = t.getBooleanOr("watchChat", true);
        r.watchActionBar = t.getBooleanOr("watchActionBar", false);
        r.watchBossBar = t.getBooleanOr("watchBossBar", false);
        r.watchScoreboard = t.getBooleanOr("watchScoreboard", false);
        r.titleWatch = parse(TitleWatch.class, t.getStringOr("titleWatch", ""), TitleWatch.Off);
        r.pattern = t.getStringOr("pattern", "");
        r.useRegex = t.getBooleanOr("useRegex", false);
        r.message = t.getStringOr("message", "");
        r.notifySound = t.getBooleanOr("notifySound", true);
        r.notifyToast = t.getBooleanOr("notifyToast", true);
        r.notifySystem = t.getBooleanOr("notifySystem", false);
        r.notifyHudText = t.getBooleanOr("notifyHudText", false);
        r.notifyTts = t.getBooleanOr("notifyTts", false);
        r.notifyChat = t.getBooleanOr("notifyChat", false);
        r.hudDuration = t.getDoubleOr("hudDuration", 4.0);
        r.cooldownSeconds = t.getDoubleOr("cooldownSeconds", 2.0);
        r.soundMode = parse(SoundMode.class, t.getStringOr("soundMode", ""), SoundMode.Default);
        r.registeredSound = t.getStringOr("registeredSound", "");
        r.customSoundPath = t.getStringOr("customSoundPath", "");
        r.volume = t.getDoubleOr("volume", 1.0);
        return r;
    }

    public AlertRule copy() {
        return fromTag(toTag());
    }

    private static <E extends Enum<E>> E parse(Class<E> c, String s, E def) {
        try {
            return Enum.valueOf(c, s);
        } catch (IllegalArgumentException e) {
            return def;
        }
    }
}
