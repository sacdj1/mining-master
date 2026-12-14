package com.sacdj.reachthrough.mixin;

import com.sacdj.reachthrough.Locks;
import meteordevelopment.meteorclient.gui.screens.ModulesScreen;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Collection;

/** Favourites window: a favourited module that's locked isn't shown. */
@Mixin(value = ModulesScreen.class, remap = false)
public abstract class AsteroidModulesScreenMixin {
    @Redirect(method = {"createFavorites", "createFavoritesW"}, at = @At(value = "INVOKE", target = "Lmeteordevelopment/meteorclient/systems/modules/Modules;getAll()Ljava/util/Collection;"))
    private Collection<Module> reachthrough$favourites(Modules modules) {
        return Locks.visible(modules.getAll());
    }
}
