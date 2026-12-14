package com.sacdj.reachthrough.mixin;

import com.sacdj.reachthrough.Locks;
import meteordevelopment.meteorclient.commands.arguments.ModuleArgumentType;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** .toggle / .bind / .settings etc.: a locked module reads as "no such module". */
@Mixin(value = ModuleArgumentType.class, remap = false)
public abstract class AsteroidModuleArgumentMixin {
    @Redirect(method = "parse(Lcom/mojang/brigadier/StringReader;)Lmeteordevelopment/meteorclient/systems/modules/Module;",
        at = @At(value = "INVOKE", target = "Lmeteordevelopment/meteorclient/systems/modules/Modules;get(Ljava/lang/String;)Lmeteordevelopment/meteorclient/systems/modules/Module;"))
    private Module reachthrough$hide(Modules modules, String name) {
        Module m = modules.get(name);
        return Locks.isLocked(m) ? null : m;
    }
}
