package com.sacdj.reachthrough.mixin;

import com.sacdj.reachthrough.commands.KeyConflictsCommand;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Clickable .keyconflicts entries: their command opens the right settings screen and never reaches the server. */
@Mixin(Screen.class)
public abstract class ScreenClickMixin {
    @Inject(method = "clickCommandAction", at = @At("HEAD"), cancellable = true)
    private static void reachthrough$keyConflictClick(LocalPlayer player, String command, Screen screen, CallbackInfo ci) {
        if (KeyConflictsCommand.handleClick(command)) ci.cancel();
    }
}
