package com.dave.nusacore.mixin;

import com.dave.nusacore.core.spawn.SpawnRate;

import net.minecraft.world.entity.MobCategory;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Replaces the vanilla per-chunk instance cap with the configured one.
 *
 * <p>Vanilla reads this number in two places — {@code SpawnState.canSpawnForCategory} and
 * {@code LocalMobCapCalculator.MobCounts.canSpawn} — and both mean the same thing: how many of a category may exist
 * per chunk before spawning stops. Lowering it is the only way to lower density; a chance alone only postpones the
 * moment a chunk fills to the vanilla cap.
 *
 * <p>Only natural spawning reads it. Spawners, spawn eggs, breeding and commands create mobs through other paths, so
 * none of them become slower or capped.
 */
@Mixin(MobCategory.class)
abstract class MobCategoryCapMixin {

    @Inject(method = "getMaxInstancesPerChunk", at = @At("RETURN"), cancellable = true)
    private void nusacore$capPerChunk(CallbackInfoReturnable<Integer> callback) {
        MobCategory self = (MobCategory) (Object) this;
        int vanilla = callback.getReturnValue();
        int capped = SpawnRate.capFor(self.getSerializedName(), vanilla);
        if (capped != vanilla) {
            callback.setReturnValue(capped);
        }
    }
}
