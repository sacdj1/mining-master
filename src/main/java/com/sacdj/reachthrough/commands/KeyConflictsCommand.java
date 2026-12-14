package com.sacdj.reachthrough.commands;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import meteordevelopment.meteorclient.commands.Command;
import meteordevelopment.meteorclient.settings.KeybindSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Lists keys that more than one thing is bound to: vanilla and other mods' controls, Asteroid module
 * toggle keys, and keybind settings inside modules.
 *   .keyconflicts      keys used by 2+ things
 *   .keyconflicts all  every bound key
 */
public class KeyConflictsCommand extends Command {
    public KeyConflictsCommand() {
        super("keyconflicts", "Shows keys that are bound to more than one thing.", "kc");
    }

    @Override
    public void build(LiteralArgumentBuilder<ClientSuggestionProvider> builder) {
        builder.executes(ctx -> {
            show(false);
            return SINGLE_SUCCESS;
        });
        builder.then(literal("all").executes(ctx -> {
            show(true);
            return SINGLE_SUCCESS;
        }));
    }

    /** One thing using a key, and where clicking it takes you. target = "controls" or a module name. */
    private record Use(String text, String target, String setting) {}

    /** Prefix of the invisible click command handled by ScreenClickMixin (never sent to the server). */
    public static final String CLICK_PREFIX = "miningmaster-open ";

    private static Component entry(Use u) {
        String cmd = CLICK_PREFIX + u.target + (u.setting == null ? "" : " " + u.setting);
        String hover = u.target.equals("controls") ? "Click: open Controls \u2192 Key Binds"
            : "Click: open " + u.text.replaceAll("\u00A7.", "").replaceAll(" \\(.*", "") + (u.setting == null ? " (its Bind is at the top)" : " \u2192 " + u.setting);
        return Component.literal(u.text).withStyle(st -> st
            .withClickEvent(new net.minecraft.network.chat.ClickEvent.RunCommand(cmd))
            .withHoverEvent(new net.minecraft.network.chat.HoverEvent.ShowText(Component.literal(hover).withStyle(net.minecraft.ChatFormatting.YELLOW)))
            .withUnderlined(true));
    }

    private void show(boolean all) {
        // key id (e.g. key.keyboard.b) -> {display name, users}
        Map<String, List<Use>> users = new LinkedHashMap<>();
        Map<String, String> display = new LinkedHashMap<>();

        for (KeyMapping km : mc.options.keyMappings) {
            if (km.isUnbound()) continue;
            String id = km.saveString();
            // Debug keys only fire together with F3, so they never clash with a plain key press.
            if (km.getName().startsWith("key.debug.")) continue;
            display.putIfAbsent(id, km.getTranslatedKeyMessage().getString());
            users.computeIfAbsent(id, k -> new ArrayList<>()).add(new Use(Component.translatable(km.getName()).getString() + " \u00A77(controls)", "controls", null));
        }

        Modules modules = Modules.get();
        if (modules != null) {
            for (Module m : com.sacdj.reachthrough.Locks.visible(modules.getAll())) {
                add(users, display, m.keybind, new Use(m.title + " \u00A77(toggle)", m.name, null));
                for (SettingGroup g : m.settings) {
                    for (Setting<?> s : g) {
                        if (s instanceof KeybindSetting ks) add(users, display, ks.get(), new Use(m.title + " \u00A77\u2192 " + s.title, m.name, s.name));
                    }
                }
            }
        }

        int shown = 0;
        info(all ? "All bound keys (click an entry to change it):" : "Keys used by more than one thing (click an entry to change it):");
        for (Map.Entry<String, List<Use>> e : users.entrySet()) {
            if (!all && e.getValue().size() < 2) continue;
            shown++;
            net.minecraft.ChatFormatting color = e.getValue().size() > 1 ? net.minecraft.ChatFormatting.RED : net.minecraft.ChatFormatting.GREEN;
            net.minecraft.network.chat.MutableComponent line = Component.literal(display.get(e.getKey())).withStyle(color).append(Component.literal(": ").withStyle(net.minecraft.ChatFormatting.WHITE));
            boolean first = true;
            for (Use u : e.getValue()) {
                if (!first) line.append(Component.literal(", ").withStyle(net.minecraft.ChatFormatting.WHITE));
                first = false;
                line.append(entry(u));
            }
            info(line);
        }
        if (shown == 0) info(all ? "Nothing is bound." : "\u00A7aNo key is used twice.");
        else if (!all) info("\u00A77Keybinds with Ctrl/Shift/Alt held are listed with the modifier. F3 debug keys are skipped.");
    }

    private static void add(Map<String, List<Use>> users, Map<String, String> display, Keybind kb, Use who) {
        if (kb == null || !kb.isSet() || kb.key == null) return;
        // Binds with modifiers (e.g. Ctrl+B) only clash with the same combo, so group them by the full combo.
        String id = kb.hasMods() ? "combo:" + kb : kb.key.getName();
        display.putIfAbsent(id, kb.hasMods() ? kb.toString() : kb.key.getDisplayName().getString());
        users.computeIfAbsent(id, k -> new ArrayList<>()).add(who);
    }

    // ---- opening the place to rebind (from ScreenClickMixin) ----

    private static net.minecraft.client.gui.screens.Screen pending;
    private static int pendingTicks;

    /** Handles a clicked entry. Returns true if the command was ours. */
    public static boolean handleClick(String command) {
        String c = command.startsWith("/") ? command.substring(1) : command;
        if (!c.startsWith(CLICK_PREFIX)) return false;
        String[] p = c.substring(CLICK_PREFIX.length()).trim().split(" ");
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (p[0].equals("controls")) {
            pending = new net.minecraft.client.gui.screens.options.controls.KeyBindsScreen(null, mc.options);
        } else {
            Module m = Modules.get().get(p[0]);
            if (m == null) return true;
            pending = meteordevelopment.meteorclient.gui.GuiThemes.get().moduleScreen(m);
            if (p.length > 1) {
                for (SettingGroup g : m.settings) for (Setting<?> s : g) if (s.name.equals(p[1])) {
                    meteordevelopment.meteorclient.utils.player.ChatUtils.info("Opened %s: the bind is \u00A7e%s\u00A77 in the \u00A7e%s\u00A77 group.", m.title, s.title, g.name);
                }
            }
        }
        pendingTicks = 2; // after the chat screen has closed
        return true;
    }

    /** Called every tick (ActivationWatchdog). */
    public static void tick() {
        if (pending == null || --pendingTicks > 0) return;
        net.minecraft.client.Minecraft.getInstance().gui.setScreen(pending);
        pending = null;
    }
}
