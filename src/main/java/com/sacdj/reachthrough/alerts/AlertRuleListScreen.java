package com.sacdj.reachthrough.alerts;

import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.WindowScreen;
import meteordevelopment.meteorclient.gui.widgets.containers.WHorizontalList;
import meteordevelopment.meteorclient.gui.widgets.containers.WTable;
import meteordevelopment.meteorclient.gui.widgets.pressable.WCheckbox;
import net.minecraft.client.Minecraft;

import java.util.List;

/** Alerts rules: one row per rule with an on/off box, Edit, Copy and remove. */
public class AlertRuleListScreen extends WindowScreen {
    private final AlertRuleListSetting setting;
    private WTable table;

    public AlertRuleListScreen(GuiTheme theme, AlertRuleListSetting setting) {
        super(theme, "Alert Rules");
        this.setting = setting;
    }

    @Override
    public void initWidgets() {
        table = add(theme.table()).expandX().widget();
        build();
    }

    private void build() {
        table.clear();
        table.add(theme.label("Each rule watches the places you pick for text matching its pattern, then alerts you the ways you pick.", 420));
        table.row();
        table.add(theme.horizontalSeparator()).expandX();
        table.row();

        for (AlertRule rule : List.copyOf(setting.get())) {
            String name = rule.name.isBlank() ? "(unnamed rule)" : rule.name;
            table.add(theme.label(name)).expandCellX();
            String pat = rule.pattern.isEmpty() ? "(no pattern)" : "\"" + (rule.pattern.length() > 30 ? rule.pattern.substring(0, 29) + "…" : rule.pattern) + "\"";
            table.add(theme.label(rule.sources() + " - " + pat + (rule.badRegex() ? " (bad regex)" : "")));

            WHorizontalList row = table.add(theme.horizontalList()).expandCellX().widget();
            WCheckbox on = row.add(theme.checkbox(rule.enabled)).right().widget();
            on.action = () -> {
                rule.enabled = on.checked;
                setting.onChanged();
            };
            row.add(theme.button("Edit")).right().widget().action = () -> edit(rule);
            row.add(theme.button("Copy")).right().widget().action = () -> {
                AlertRule c = rule.copy();
                c.name = rule.name + " copy";
                setting.get().add(setting.get().indexOf(rule) + 1, c);
                setting.onChanged();
                build();
            };
            row.add(theme.minus()).right().widget().action = () -> {
                setting.get().remove(rule);
                setting.onChanged();
                build();
            };
            table.row();
        }

        if (!setting.get().isEmpty()) {
            table.add(theme.horizontalSeparator()).expandX();
            table.row();
        }
        table.add(theme.button("Add Rule")).expandX().widget().action = () -> {
            AlertRule rule = new AlertRule();
            rule.name = "Rule " + (setting.get().size() + 1);
            setting.get().add(rule);
            setting.onChanged();
            edit(rule);
        };
    }

    private void edit(AlertRule rule) {
        AlertRuleEditScreen screen = new AlertRuleEditScreen(theme, rule);
        screen.onClosed(() -> {
            setting.onChanged();
            build();
        });
        Minecraft.getInstance().gui.setScreen(screen);
    }
}
