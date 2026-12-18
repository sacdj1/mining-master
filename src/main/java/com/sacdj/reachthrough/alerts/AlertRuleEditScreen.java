package com.sacdj.reachthrough.alerts;

import com.sacdj.reachthrough.modules.Alerts;
import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.WindowScreen;
import meteordevelopment.meteorclient.gui.screens.settings.SoundEventListSettingScreen;
import meteordevelopment.meteorclient.gui.widgets.WLabel;
import meteordevelopment.meteorclient.gui.widgets.containers.WTable;
import meteordevelopment.meteorclient.gui.widgets.input.WDoubleEdit;
import meteordevelopment.meteorclient.gui.widgets.input.WDropdown;
import meteordevelopment.meteorclient.gui.widgets.input.WTextBox;
import meteordevelopment.meteorclient.gui.widgets.pressable.WCheckbox;
import meteordevelopment.meteorclient.settings.SoundEventListSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvent;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Edits one {@link AlertRule}. Rebuilt when a choice shows or hides other rows. */
public class AlertRuleEditScreen extends WindowScreen {
    private final AlertRule rule;
    private WTable table;

    public AlertRuleEditScreen(GuiTheme theme, AlertRule rule) {
        super(theme, "Edit Alert Rule");
        this.rule = rule;
    }

    @Override
    public void initWidgets() {
        table = add(theme.table()).expandX().widget();
        build();
    }

    private void build() {
        table.clear();

        table.add(theme.label("Name"));
        WTextBox name = table.add(theme.textBox(rule.name)).expandX().widget();
        name.action = () -> { if (!name.get().isBlank()) rule.name = name.get(); };
        table.row();

        table.add(theme.label("Pattern"));
        WTextBox pattern = table.add(theme.textBox(rule.pattern)).expandX().widget();
        pattern.action = () -> rule.pattern = pattern.get();
        table.row();
        note("Plain text matches anywhere, ignoring case. With Use Regex on it's a Java regex (add (?i) to ignore case).");
        checkbox("Use Regex", rule.useRegex, v -> rule.useRegex = v, true);

        table.add(theme.label("Message"));
        WTextBox message = table.add(theme.textBox(rule.message)).expandX().widget();
        message.action = () -> rule.message = message.get();
        table.row();
        note("What the alert says. Empty = the matched text. With regex on, $1, $2... are the pattern's groups.");

        separator();
        heading("Watch");
        checkbox("Chat", rule.watchChat, v -> rule.watchChat = v, false);
        checkbox("Action bar", rule.watchActionBar, v -> rule.watchActionBar = v, false);
        checkbox("Boss bar", rule.watchBossBar, v -> rule.watchBossBar = v, false);
        checkbox("Sidebar (scoreboard)", rule.watchScoreboard, v -> rule.watchScoreboard = v, false);
        table.add(theme.label("Title / subtitle"));
        WDropdown<AlertRule.TitleWatch> tw = table.add(theme.dropdown(rule.titleWatch)).expandCellX().widget();
        tw.action = () -> rule.titleWatch = tw.get();
        table.row();
        note("Boss bars and the sidebar alert when their text changes to something that matches, not every frame it stays.");

        table.add(theme.label("Cooldown (seconds)"));
        WDoubleEdit cd = table.add(theme.doubleEdit(rule.cooldownSeconds, 0, 300)).expandX().widget();
        cd.action = () -> rule.cooldownSeconds = cd.get();
        table.row();
        note("How long the rule stays quiet after it fires, even if the same text comes again.");

        separator();
        heading("Alert with");
        checkbox("Sound", rule.notifySound, v -> rule.notifySound = v, true);
        checkbox("Toast (popup in the corner)", rule.notifyToast, v -> rule.notifyToast = v, false);
        checkbox("Desktop notification", rule.notifySystem, v -> rule.notifySystem = v, false);
        checkbox("HUD text (Alerts HUD element)", rule.notifyHudText, v -> rule.notifyHudText = v, true);
        if (rule.notifyHudText) {
            table.add(theme.label("HUD text seconds"));
            WDoubleEdit d = table.add(theme.doubleEdit(rule.hudDuration, 0.5, 60)).expandX().widget();
            d.action = () -> rule.hudDuration = d.get();
            table.row();
        }
        checkbox("Text to speech (reads it aloud)", rule.notifyTts, v -> rule.notifyTts = v, false);
        checkbox("Chat message (only you see it)", rule.notifyChat, v -> rule.notifyChat = v, false);

        if (rule.notifySound) soundSection();

        separator();
        table.add(theme.button("Test this rule")).expandX().widget().action = () -> Alerts.testRule(rule);
        table.row();
        table.add(theme.button("Back")).expandX().widget().action = this::onClose;
    }

    private void soundSection() {
        separator();
        table.add(theme.label("Sound"));
        WDropdown<AlertRule.SoundMode> mode = table.add(theme.dropdown(rule.soundMode)).expandCellX().widget();
        mode.action = () -> {
            rule.soundMode = mode.get();
            build();
        };
        table.row();

        switch (rule.soundMode) {
            case Default -> note("Uses the Alerts module's own sound (Sound group in its settings).");
            case Registered -> {
                table.add(theme.label("Game sound"));
                WLabel label = table.add(theme.label(rule.registeredSound.isBlank() ? "None" : rule.registeredSound)).expandCellX().widget();
                table.add(theme.button("Select")).widget().action = () -> {
                    List<SoundEvent> initial = new ArrayList<>();
                    SoundEvent cur = AlertOutput.registered(rule.registeredSound);
                    if (cur != null) initial.add(cur);
                    SoundEventListSetting temp = new SoundEventListSetting("sound", "The sound this rule plays (the last one picked).", initial, list -> {
                        rule.registeredSound = list.isEmpty() ? "" : list.get(list.size() - 1).location().toString();
                        label.set(rule.registeredSound.isBlank() ? "None" : rule.registeredSound);
                    }, null, null);
                    temp.set(new ArrayList<>(initial));
                    Minecraft.getInstance().gui.setScreen(new SoundEventListSettingScreen(theme, temp));
                };
                table.row();
            }
            case CustomFile -> {
                table.add(theme.label("Sound file"));
                WLabel label = table.add(theme.label(fileName())).expandCellX().widget();
                table.add(theme.button("Choose File...")).widget().action = () -> AlertsUi.chooseOgg(rule.customSoundPath, path -> {
                    rule.customSoundPath = path;
                    label.set(fileName());
                });
                table.row();
                table.add(theme.label("Or type the path"));
                WTextBox path = table.add(theme.textBox(rule.customSoundPath)).expandX().widget();
                path.action = () -> rule.customSoundPath = path.get();
                table.row();
                note("Any .ogg file on your computer.");
            }
        }

        table.add(theme.label("Volume"));
        WDoubleEdit vol = table.add(theme.doubleEdit(rule.volume, 0, 2)).expandX().widget();
        vol.action = () -> rule.volume = vol.get();
        table.row();
        note("Multiplies the module's volume: 1 = no change.");
    }

    private String fileName() {
        return rule.customSoundPath.isBlank() ? "None" : new File(rule.customSoundPath).getName();
    }

    private void checkbox(String label, boolean value, Consumer<Boolean> set, boolean rebuild) {
        table.add(theme.label(label));
        WCheckbox box = table.add(theme.checkbox(value)).expandCellX().right().widget();
        box.action = () -> {
            set.accept(box.checked);
            if (rebuild) build();
        };
        table.row();
    }

    private void note(String text) {
        table.add(theme.label(text, 420)).expandX();
        table.row();
    }

    private void heading(String text) {
        table.add(theme.label(text, true));
        table.row();
    }

    private void separator() {
        table.add(theme.horizontalSeparator()).expandX();
        table.row();
    }
}
