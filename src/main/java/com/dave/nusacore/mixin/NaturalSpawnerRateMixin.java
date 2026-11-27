package com.dave.nusacore.mixin;

import com.dave.nusacore.core.spawn.SpawnRate;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.chunk.LevelChunk;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Drops a share of natural spawn passes, per category, before any position is tried.
 *
 * <p>The hook sits on {@code spawnCategoryForChunk} rather than on the per-position method: one roll per chunk,
 * per category, per tick is enough to thin the spawns, and it costs one random number instead of one per candidate
 * position.
 *
 * <p>This is the only path vanilla uses for natural spawning. Spawner blocks, spawn eggs, breeding, structure spawns
 * and {@code /summon} call other entry points, so a reduced rate here never touches a dungeon, a trial chamber, or a
 * player's own animals.
 */
@Mixin(NaturalSpawner.class)
abstract class NaturalSpawnerRateMixin {

    @Inject(method = "spawnCategoryForChunk", at = @At("HEAD"), cancellable = true)
    private static void nusacore$thinSpawnPass(MobCategory category, ServerLevel level, LevelChunk chunk,
            NaturalSpawner.SpawnPredicate predicate, NaturalSpawner.AfterSpawnCallback callback,
            CallbackInfo info) {
        if (SpawnRate.refused(category.getSerializedName(), level.getRandom().nextDouble())) {
            info.cancel();
        }
    }
}
