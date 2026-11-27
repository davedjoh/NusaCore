package com.dave.nusacore.core.claim;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

/**
 * Builds a {@link ClaimKey} from a world position.
 *
 * <p>This is the only place the game's position meets the claim model. A position yields a one-block key: the claim
 * model is a rectangle, so "which claim covers this block" is a containment question, not an equality question.
 * {@link com.dave.nusacore.core.cache.ClaimCache#get} answers it by containment.
 *
 * <p>The dimension is the level's namespaced identifier, never folded into coordinates, so the same position in two
 * dimensions stays two distinct keys.
 */
public final class ClaimKeys {
    private ClaimKeys() {
    }

    /** The claim key at {@code pos} in {@code level}. */
    public static ClaimKey at(Level level, BlockPos pos) {
        return at(dimensionOf(level), pos);
    }

    /** The claim key at {@code pos} in {@code dimension}. */
    public static ClaimKey at(String dimension, BlockPos pos) {
        return ClaimKey.at(dimension, pos.getX(), pos.getZ());
    }

    /** The whole chunk containing {@code pos}, for callers that claim a vanilla chunk. */
    public static ClaimKey chunkAt(Level level, BlockPos pos) {
        return ClaimKey.fromChunk(dimensionOf(level), pos.getX() >> 4, pos.getZ() >> 4);
    }

    /** The whole chunk containing an entity's current block position. */
    public static ClaimKey chunkAt(Entity entity) {
        return chunkAt(entity.level(), entity.blockPosition());
    }

    /**
     * The persisted dimension identifier of a level.
     *
     * <p>The 1.21.1 mappings expose the namespaced identifier through {@code ResourceKey#location()}. That identifier
     * is what the schema stores, so the same position in two dimensions stays two keys.
     */
    public static String dimensionOf(Level level) {
        return level.dimension().location().toString();
    }

    /** The claim key at an entity's current block position. */
    public static ClaimKey at(Entity entity) {
        return at(entity.level(), entity.blockPosition());
    }
}
