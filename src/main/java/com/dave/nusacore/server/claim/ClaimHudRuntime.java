package com.dave.nusacore.server.claim;

import com.dave.nusacore.core.claim.*;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.network.ClaimHudPayload;
import com.dave.nusacore.network.ClaimMenuProtocol;
import com.dave.nusacore.server.storage.ClaimStorageLifecycle;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Pushes the land HUD chip to players who may see it, and only when the answer changes.
 *
 * <p>The comparison is the same one the menu subscription uses: a chip is rebuilt from the committed cache on an
 * interval, and a packet is sent only when the status, the detail line, or the claim count differs from what that
 * player already has. Standing still is free; walking into a new chunk costs one small packet.
 *
 * <p>A player without the permission node is dropped from the map rather than sent a chip that the client would then
 * have to hide, so the permission is enforced where the data is, not only in the renderer.
 */
public final class ClaimHudRuntime {
    /** Ten ticks is twice a second: fast enough to feel immediate, cheap enough to ignore in a profile. */
    static final int INTERVAL_TICKS = 10;

    private record Last(String dimension, int chunkX, int chunkZ, ClaimMenuView.Status status, String detail,
            int owned) { }

    private final Map<UUID, Last> lastSent = new HashMap<>();
    private long ticks;

    public static void install() {
        ClaimMenuProtocol.register();
        new ClaimHudRuntime().register();
        logInstalled();
    }

    private void register() {
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                lastSent.remove(handler.getPlayer().getUUID()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> lastSent.clear());
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            // ask for a first answer as soon as the player is in the world
            if (ServerPlayNetworking.canSend(handler.getPlayer(), ClaimHudPayload.TYPE)) {
                lastSent.remove(handler.getPlayer().getUUID());
            }
        });        ServerTickEvents.END_SERVER_TICK.register(server -> {
            ticks++;
            if (ticks % INTERVAL_TICKS != 0) return;
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                if (!ServerPlayNetworking.canSend(player, ClaimHudPayload.TYPE)) {
                    lastSent.remove(player.getUUID());
                    continue;
                }
                if (!PermissionNodes.check(player, PermissionNodes.HUD_VIEW)) {
                    lastSent.remove(player.getUUID());
                    continue;
                }
                var payload = snapshot(player);
                var previous = lastSent.get(player.getUUID());
                if (previous != null
                        && previous.dimension.equals(payload.dimension())
                        && previous.chunkX == payload.chunkX()
                        && previous.chunkZ == payload.chunkZ()
                        && previous.status == payload.status()
                        && previous.detail.equals(payload.detail())
                        && previous.owned == payload.ownedClaimCount()) {
                    continue;
                }
                ServerPlayNetworking.send(player, payload);
                lastSent.put(player.getUUID(), new Last(payload.dimension(), payload.chunkX(), payload.chunkZ(),
                        payload.status(), payload.detail(), payload.ownedClaimCount()));
            }
        });
    }

    /** One player's chip, built from the committed cache. Package-visible so a test can drive it without a tick. */
    ClaimHudPayload snapshot(ServerPlayer player) {
        String dimension = ClaimKeys.dimensionOf(player.level());
        var pos = ClaimKeys.at(player);
        var store = ClaimStorageLifecycle.store().orElse(null);
        boolean ready = ClaimStorageLifecycle.ready() && store != null;
        Claim claim = ready ? store.findCached(new ClaimKey(dimension, pos.chunkX(), pos.chunkZ())).orElse(null) : null;
        int owned = ownedCount(player, store);
        var chip = LandHudView.chip(ready, claim, player.getUUID(), owned);
        return new ClaimHudPayload(ClaimMenuProtocol.PROTOCOL_VERSION, dimension, pos.chunkX(), pos.chunkZ(),
                chip.status(), chip.detail(), chip.ownedClaimCount());
    }

    private static int ownedCount(ServerPlayer player, ClaimStore store) {
        if (store == null) return 0;
        int count = 0;
        for (Claim claim : store.cachedClaims()) {
            if (claim.owner() instanceof ClaimOwner.Player owner && owner.uuid().equals(player.getUUID())) {
                count++;
                if (count >= 1) return 1;   // the allowance is one; more than that is not a chip concern
            }
        }
        return count;
    }

    static void logInstalled() {
        LoggerFactory.getLogger("nusacore").info("Land HUD chip enabled");
    }
}