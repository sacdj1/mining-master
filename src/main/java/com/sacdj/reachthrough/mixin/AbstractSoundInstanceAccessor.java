package com.sacdj.reachthrough.mixin;

import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(AbstractSoundInstance.class)
public interface AbstractSoundInstanceAccessor {
    @Accessor("volume")
    float reachthrough$getVolume();

    @Accessor("volume")
    void reachthrough$setVolume(float volume);

    @Accessor("pitch")
    float reachthrough$getPitch();
}
