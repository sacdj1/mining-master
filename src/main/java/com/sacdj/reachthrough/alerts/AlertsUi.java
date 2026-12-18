package com.sacdj.reachthrough.alerts;

import meteordevelopment.meteorclient.gui.utils.SettingsWidgetFactory;
import net.minecraft.client.Minecraft;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** Settings widgets for Alerts: buttons ({@link ActionSetting}) and the "Manage Rules" button. */
public final class AlertsUi {
    private AlertsUi() {}

    public static void install() {
        SettingsWidgetFactory.registerCustomFactory(ActionSetting.class, theme -> (table, setting) -> {
            ActionSetting a = (ActionSetting) setting;
            table.add(theme.button(a.buttonText)).expandCellX().widget().action = a.action;
        });
        SettingsWidgetFactory.registerCustomFactory(AlertRuleListSetting.class, theme -> (table, setting) -> {
            AlertRuleListSetting s = (AlertRuleListSetting) setting;
            int n = s.get().size();
            table.add(theme.button("Manage Rules (" + n + ")")).expandCellX().widget().action =
                () -> Minecraft.getInstance().gui.setScreen(new AlertRuleListScreen(theme, s));
        });
    }

    /**
     * Opens the system's file picker for an .ogg file, off the render thread, and hands the chosen path to
     * {@code then} on the render thread. Nothing happens if it's cancelled or no picker is available.
     */
    public static void chooseOgg(String current, Consumer<String> then) {
        Thread t = new Thread(() -> {
            String path = pick(current);
            if (path != null && !path.isBlank()) Minecraft.getInstance().execute(() -> then.accept(path.strip()));
        }, "Mining Master file picker");
        t.setDaemon(true);
        t.start();
    }

    private static String pick(String current) {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String dir = current == null || current.isBlank() ? System.getProperty("user.home") : new File(current).getParent();
        List<List<String>> tries;
        if (os.contains("win")) {
            String ps = "Add-Type -AssemblyName System.Windows.Forms; $d = New-Object System.Windows.Forms.OpenFileDialog;"
                + "$d.Filter = 'OGG sounds (*.ogg)|*.ogg'; $d.InitialDirectory = '" + (dir == null ? "" : dir.replace("'", "''")) + "';"
                + "if ($d.ShowDialog() -eq 'OK') { $d.FileName }";
            tries = List.of(List.of("powershell", "-NoProfile", "-STA", "-Command", ps));
        } else if (os.contains("mac")) {
            tries = List.of(List.of("osascript", "-e", "POSIX path of (choose file of type {\"ogg\"} with prompt \"Choose a sound (.ogg)\")"));
        } else {
            String start = (dir == null ? System.getProperty("user.home") : dir) + "/";
            tries = List.of(
                List.of("zenity", "--file-selection", "--title=Choose a sound (.ogg)", "--file-filter=OGG sounds | *.ogg", "--filename=" + start),
                List.of("kdialog", "--getopenfilename", start, "*.ogg"));
        }
        for (List<String> cmd : tries) {
            try {
                Process p = new ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD).start();
                String out;
                try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                    out = r.readLine();
                }
                p.waitFor();
                return out; // the picker ran: null/empty = cancelled
            } catch (Exception e) {
                // not installed: try the next one
            }
        }
        return null;
    }
}
