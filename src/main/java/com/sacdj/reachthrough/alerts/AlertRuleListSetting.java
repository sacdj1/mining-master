package com.sacdj.reachthrough.alerts;

import meteordevelopment.meteorclient.settings.IVisible;
import meteordevelopment.meteorclient.settings.Setting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** The Alerts rule list. Shown as a "Manage Rules" button (see {@link AlertsUi}). */
public class AlertRuleListSetting extends Setting<List<AlertRule>> {
    public AlertRuleListSetting(String name, String description, List<AlertRule> defaultValue, Consumer<List<AlertRule>> onChanged,
                                Consumer<Setting<List<AlertRule>>> onModuleActivated, IVisible visible) {
        super(name, description, defaultValue, onChanged, onModuleActivated, visible);
    }

    @Override
    protected List<AlertRule> parseImpl(String str) {
        return new ArrayList<>();
    }

    @Override
    protected boolean isValueValid(List<AlertRule> value) {
        return true;
    }

    @Override
    protected void resetImpl() {
        List<AlertRule> list = new ArrayList<>();
        for (AlertRule r : defaultValue) list.add(r.copy());
        value = list;
    }

    @Override
    protected CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (AlertRule r : get()) list.add(r.toTag());
        tag.put("value", list);
        return tag;
    }

    @Override
    protected List<AlertRule> load(CompoundTag tag) {
        get().clear();
        for (Tag t : tag.getListOrEmpty("value")) {
            if (t instanceof CompoundTag c) get().add(AlertRule.fromTag(c));
        }
        return get();
    }

    public static class Builder extends SettingBuilder<Builder, List<AlertRule>, AlertRuleListSetting> {
        public Builder() {
            super(new ArrayList<>(0));
        }

        @Override
        public AlertRuleListSetting build() {
            return new AlertRuleListSetting(name, description, defaultValue, onChanged, onModuleActivated, visible);
        }
    }
}
