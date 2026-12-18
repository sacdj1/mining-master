package com.sacdj.reachthrough.alerts;

import meteordevelopment.meteorclient.settings.IVisible;
import meteordevelopment.meteorclient.settings.Setting;
import net.minecraft.nbt.CompoundTag;

/** A button in a module's settings (Asteroid has no ButtonSetting). Saves nothing. Drawn by {@link AlertsUi}. */
public class ActionSetting extends Setting<Boolean> {
    public final String buttonText;
    public final Runnable action;

    public ActionSetting(String name, String description, String buttonText, Runnable action, IVisible visible) {
        super(name, description, false, v -> {}, null, visible);
        this.buttonText = buttonText;
        this.action = action;
    }

    @Override
    protected Boolean parseImpl(String str) {
        action.run(); // ".alerts test-sound run" from chat also presses it
        return false;
    }

    @Override
    protected boolean isValueValid(Boolean value) {
        return true;
    }

    @Override
    protected CompoundTag save(CompoundTag tag) {
        return tag;
    }

    @Override
    protected Boolean load(CompoundTag tag) {
        return false;
    }

    public static class Builder extends SettingBuilder<Builder, Boolean, ActionSetting> {
        private String buttonText = "Run";
        private Runnable action = () -> {};

        public Builder() {
            super(false);
        }

        public Builder buttonText(String t) {
            buttonText = t;
            return this;
        }

        public Builder action(Runnable a) {
            action = a;
            return this;
        }

        @Override
        public ActionSetting build() {
            return new ActionSetting(name, description, buttonText, action, visible);
        }
    }
}
