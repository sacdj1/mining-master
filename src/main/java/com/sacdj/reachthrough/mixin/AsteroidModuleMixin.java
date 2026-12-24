package com.sacdj.reachthrough.mixin;

import com.sacdj.reachthrough.Locks;
import meteordevelopment.meteorclient.systems.modules.Module;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A locked module can't be switched on by anything: keybind, .toggle, the GUI or a saved config. */
@Mixin(value = Module.class, remap = false)
public abstract class AsteroidModuleMixin {
    @Inject(method = "activate(Z)V", at = @At("HEAD"), cancellable = true)
    private void reachthrough$blockLocked(boolean msg, CallbackInfo ci) {
        if (Locks.isLocked((Module) (Object) this) || com.sacdj.reachthrough.OnlyOnPlot.holdBack((Module) (Object) this)) { ci.cancel(); return; }
        // Freecam only works on the Mining Masters plot.
        if ((Object) this instanceof meteordevelopment.meteorclient.systems.modules.render.Freecam && !com.sacdj.reachthrough.ServerInfo.onPlot()) {
            ci.cancel();
            if (msg) meteordevelopment.meteorclient.utils.player.ChatUtils.warning("Freecam only works on the Mining Masters plot.");
        }
    }

    /** A module waiting for the plot (only-on-plot) saves as on. */
    @Inject(method = "toTag", at = @At("RETURN"))
    private void reachthrough$saveWaiting(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.nbt.CompoundTag> cir) {
        com.sacdj.reachthrough.OnlyOnPlot.save((Module) (Object) this, cir.getReturnValue());
    }

    /** No "X toggled on/off" chat message for a locked module (its key bind or .toggle). */
    @Inject(method = "sendToggledMsg", at = @At("HEAD"), cancellable = true)
    private void reachthrough$noLockedMsg(CallbackInfo ci) {
        if (Locks.isLocked((Module) (Object) this) || com.sacdj.reachthrough.OnlyOnPlot.quiet()) ci.cancel();
        else if ((Object) this instanceof meteordevelopment.meteorclient.systems.modules.render.Freecam && !com.sacdj.reachthrough.ServerInfo.onPlot()) ci.cancel();
    }

    /** Freecam: its text says where it works (shown at the top of its settings). */
    @Inject(method = "getDescription", at = @At("RETURN"), cancellable = true)
    private void reachthrough$freecamNote(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<String> cir) {
        if ((Object) this instanceof meteordevelopment.meteorclient.systems.modules.render.Freecam && com.sacdj.reachthrough.FreecamCollision.forced())
            cir.setReturnValue(cir.getReturnValue() + " Works on the Mining Masters plot. The camera stops at walls.");
    }
}
