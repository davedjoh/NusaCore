package com.dave.nusacore.server.claim;

import com.dave.nusacore.core.claim.Claim;
import com.dave.nusacore.core.claim.ClaimBorderGeometry;
import com.dave.nusacore.core.claim.ClaimKey;
import com.dave.nusacore.core.claim.ClaimKeys;
import com.dave.nusacore.core.claim.ClaimOwner;
import com.dave.nusacore.core.claim.ClaimStore;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.server.storage.ClaimStorageLifecycle;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Draws the outline of claimed chunks around players who switched {@code /claim border} on.
 *
 * <p>Read-only: it looks claims up in the committed cache and sends particles, and never changes a claim. Nothing is
 * drawn until the initial claim load has succeeded, so an unloaded or unavailable store shows no outline instead of
 * a wrong one. Particles go to the toggled-on player only, because the colours mean "yours" or "someone else's"
 * from that player's point of view and would mislead anyone else who saw them.
 *
 * <p>Cost is bounded: at most nine chunks, {@code 64 / STEP} particles each, twice a second, only for players who
 * asked for it, and in practice most of those nine are unclaimed and cost nothing. Toggle state is in memory only
 * and is dropped on disconnect and on server stop.
 */
public final class ClaimBorderRuntime {
    /** Twice a second, the same cadence as the land HUD. */
    static final int INTERVAL_TICKS = 10;
    /** Chunks drawn on each side of the player's chunk: 1 means a 3 by 3 area. */
    static final int RADIUS_CHUNKS = 1;
    /** Blocks between particles along an edge. */
    static final int STEP = 2;

    private static final Set<UUID> ENABLED = ConcurrentHashMap.newKeySet();

    private long ticks;

    private ClaimBorderRuntime() {
    }

    /** Registers the tick and cleanup hooks. Called once from the server entrypoint. */
    public static void install() {
        new ClaimBorderRuntime().register();
    }

    /**
     * Turns the outline on for a player if it was off, and off if it was on.
     *
     * @return true when the outline is now on
     */
    public static boolean toggle(UUID player) {
        if (ENABLED.remove(player)) {
            return false;
        }
        ENABLED.add(player);
        return true;
    }

    /** Whether the outline is currently on for a player. Package-visible for tests. */
    static boolean enabled(UUID player) {
        return ENABLED.contains(player);
    }

    private void register() {
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                ENABLED.remove(handler.getPlayer().getUUID()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> ENABLED.clear());
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            ticks++;
            if (ticks % INTERVAL_TICKS != 0 || ENABLED.isEmpty()) return;
            ClaimStore store = ClaimStorageLifecycle.store().orElse(null);
            if (store == null || !ClaimStorageLifecycle.ready()) return;
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                if (!ENABLED.contains(player.getUUID())) continue;
                if (!PermissionNodes.check(player, PermissionNodes.CLAIM_CREATE)) {
                    ENABLED.remove(player.getUUID());
                    continue;
                }
                draw(player, store);
            }
        });
    }

    private static void draw(ServerPlayer player, ClaimStore store) {
        if (!(player.level() instanceof ServerLevel level)) return;
        String dimension = ClaimKeys.dimensionOf(level);
        ClaimKey here = ClaimKeys.at(player);
        double y = player.getY() + 1.0;
        java.util.Set<ClaimKey> drawn = new java.util.HashSet<>();
        for (int dx = -RADIUS_CHUNKS; dx <= RADIUS_CHUNKS; dx++) {
            for (int dz = -RADIUS_CHUNKS; dz <= RADIUS_CHUNKS; dz++) {
                ClaimKey probe = ClaimKey.fromChunk(dimension, here.chunkX() + dx, here.chunkZ() + dz);
                Claim claim = store.findCached(probe).orElse(null);
                // A rectangle can cover several chunks, so each claim is drawn once rather than once per chunk.
                if (claim == null || !drawn.add(claim.key())) continue;
                SimpleParticleType particle = particleFor(claim, player.getUUID());
                for (ClaimBorderGeometry.Point p : ClaimBorderGeometry.perimeter(claim.key(), y, STEP)) {
                    level.sendParticles(player, particle, false, p.x(), p.y(), p.z(), 1, 0.0, 0.0, 0.0, 0.0);
                }
            }
        }
    }

    /** Green for land the viewer owns or is trusted on, white for administrator land, orange for anyone else's. */
    static SimpleParticleType particleFor(Claim claim, UUID viewer) {
        if (claim.owner() instanceof ClaimOwner.Admin) {
            return ParticleTypes.END_ROD;
        }
        boolean owner = claim.owner() instanceof ClaimOwner.Player p && p.uuid().equals(viewer);
        if (owner || !claim.trustedPermissions(viewer).isEmpty()) {
            return ParticleTypes.HAPPY_VILLAGER;
        }
        return ParticleTypes.FLAME;
    }
}
