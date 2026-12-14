package com.sacdj.reachthrough.mixin;

import com.sacdj.reachthrough.Locks;
import meteordevelopment.meteorclient.commands.commands.ModulesCommand;
import meteordevelopment.meteorclient.systems.modules.Category;
import meteordevelopment.meteorclient.systems.modules.Modules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.ArrayList;
import java.util.List;

/** .modules list: no dev category / locked modules while locked. */
@Mixin(value = ModulesCommand.class, remap = false)
public abstract class AsteroidModulesCommandMixin {
    @Redirect(method = "lambda$build$0", at = @At(value = "INVOKE", target = "Lmeteordevelopment/meteorclient/systems/modules/Modules;loopCategories()Ljava/lang/Iterable;"))
    private Iterable<Category> reachthrough$categories() {
        List<Category> out = new ArrayList<>();
        for (Category c : Modules.loopCategories()) if (!Locks.isLocked(c)) out.add(c);
        return out;
    }
}
