package com.sacdj.reachthrough.mixin;

import com.mojang.datafixers.util.Pair;
import com.sacdj.reachthrough.Locks;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/** Locked modules drop out of GUI search and module-name suggestions. (getAll/getGroup stay whole: saving and registering use them.) */
@Mixin(value = Modules.class, remap = false)
public abstract class AsteroidModulesMixin {
    @Inject(method = "searchTitles", at = @At("RETURN"), cancellable = true)
    private void reachthrough$titles(String text, CallbackInfoReturnable<List<Pair<Module, String>>> cir) {
        List<Pair<Module, String>> list = cir.getReturnValue();
        if (list != null) list.removeIf(p -> Locks.isLocked(p.getFirst()));
    }

    @Inject(method = "searchSettingTitles", at = @At("RETURN"), cancellable = true)
    private void reachthrough$settingTitles(String text, CallbackInfoReturnable<Set<Module>> cir) {
        Set<Module> set = cir.getReturnValue();
        if (set == null) return;
        Set<Module> out = new java.util.LinkedHashSet<>(set); // keeps the ranking order, doesn't touch Asteroid's map
        out.removeIf(Locks::isLocked);
        cir.setReturnValue(out);
    }

    @Inject(method = "getGroupEnabled", at = @At("RETURN"), cancellable = true)
    private void reachthrough$groupEnabled(meteordevelopment.meteorclient.systems.modules.Category c, CallbackInfoReturnable<Stream<Module>> cir) {
        cir.setReturnValue(cir.getReturnValue().filter(m -> !Locks.isLocked(m)));
    }

    @Inject(method = "getAllEnabled", at = @At("RETURN"), cancellable = true)
    private void reachthrough$enabled(CallbackInfoReturnable<Stream<Module>> cir) {
        cir.setReturnValue(cir.getReturnValue().filter(m -> !Locks.isLocked(m)));
    }
}
