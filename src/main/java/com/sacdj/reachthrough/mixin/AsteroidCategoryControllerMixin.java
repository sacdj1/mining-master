package com.sacdj.reachthrough.mixin;

import com.sacdj.reachthrough.Locks;
import meteordevelopment.meteorclient.systems.modules.Category;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.ArrayList;
import java.util.List;

/** Click GUI: the dev category window is gone while locked, and locked modules aren't listed. */
@Mixin(targets = "meteordevelopment.meteorclient.gui.screens.ModulesScreen$WCategoryController", remap = false)
public abstract class AsteroidCategoryControllerMixin {
    @Redirect(method = "init", at = @At(value = "INVOKE", target = "Lmeteordevelopment/meteorclient/systems/modules/Modules;loopCategories()Ljava/lang/Iterable;"))
    private Iterable<Category> reachthrough$categories() {
        List<Category> out = new ArrayList<>();
        for (Category c : Modules.loopCategories()) if (!Locks.isLocked(c)) out.add(c);
        return out;
    }

    @Redirect(method = "init", at = @At(value = "INVOKE", target = "Lmeteordevelopment/meteorclient/systems/modules/Modules;getGroup(Lmeteordevelopment/meteorclient/systems/modules/Category;)Ljava/util/List;"))
    private List<Module> reachthrough$group(Modules modules, Category category) {
        return Locks.visible(modules.getGroup(category));
    }
}
