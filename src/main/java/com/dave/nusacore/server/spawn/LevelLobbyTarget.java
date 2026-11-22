package com.dave.nusacore.server.spawn;

import com.dave.nusacore.core.spawn.LobbyService;
import com.dave.nusacore.core.spawn.SpawnSurface;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;

import java.util.Objects;

/**
 * A live server level as the {@code /lobby} destination.
 *
 * <p>The view and the teleport are built from the same level, so the resolved position always belongs to the
 * level the player is moved into. The teleport builds a {@link DimensionTransition}, the mechanism portals and
 * respawns use, so vanilla loads the destination chunk and the client follows a dimension change.
 */
public final class LevelLobbyTarget implements LobbyTarget<ServerPlayer> {
    private final ServerLevel level;
    private final SpawnSurface surface;

    public LevelLobbyTarget(ServerLevel level) {
        this.level = Objects.requireNonNull(level, "level");
        this.surface = new LevelSpawnSurface(level);
    }

    @Override
    public SpawnSurface surface() {
        return surface;
    }

    @Override
    public boolean teleport(ServerPlayer player, BlockPos destination) {
        if (player.isRemoved()) return false;
        // Unlike the newer teleport API, this version's same-dimension transition keeps the vehicle and motion.
        player.removeVehicle();
        if (player.changeDimension(new DimensionTransition(
                level,
                LobbyService.feetPosition(destination),
                Vec3.ZERO,
                player.getYRot(),
                player.getXRot(),
                DimensionTransition.DO_NOTHING)) == null) return false;
        player.setDeltaMovement(Vec3.ZERO);
        return true;
    }
}
