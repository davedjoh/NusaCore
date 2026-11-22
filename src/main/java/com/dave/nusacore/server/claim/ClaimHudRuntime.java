package com.dave.nusacore.server.claim;

import com.dave.nusacore.core.claim.Claim;
import com.dave.nusacore.core.claim.ClaimKey;
import com.dave.nusacore.core.claim.ClaimKeys;
import com.dave.nusacore.core.claim.ClaimOwner;
import com.dave.nusacore.core.claim.ClaimStore;
import com.dave.nusacore.core.claim.LandHudView;
import com.dave.nusacore.core.currency.CurrencyHudState;
import com.dave.nusacore.core.currency.CurrencyService;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.network.ClaimHudPayload;
import com.dave.nusacore.network.ClaimMenuProtocol;
import com.dave.nusacore.server.storage.ClaimStorageLifecycle;
import com.dave.nusacore.server.storage.CurrencyStorageLifecycle;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Pushes read-only sidebar snapshots from committed caches. Unchanged snapshots are not resent. */
public final class ClaimHudRuntime {
    private static final int INTERVAL_TICKS = 10;

    private final Map<UUID, ClaimHudPayload> lastSent = new HashMap<>();
    private long ticks;

    public static void install() {
        ClaimMenuProtocol.register();
        new ClaimHudRuntime().register();
        LoggerFactory.getLogger("nusacore").info("NusaCore sidebar snapshot enabled");
    }

    private void register() {
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                lastSent.remove(handler.getPlayer().getUUID()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> lastSent.clear());
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                lastSent.remove(handler.getPlayer().getUUID()));
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (++ticks % INTERVAL_TICKS != 0) return;
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                UUID id = player.getUUID();
                if (!ServerPlayNetworking.canSend(player, ClaimHudPayload.TYPE)) {
                    lastSent.remove(id);
                    continue;
                }
                publish(id, PermissionNodes.check(player, PermissionNodes.HUD_VIEW), () -> snapshot(player),
                        packet -> ServerPlayNetworking.send(player, packet));
            }
        });
    }

    void publish(UUID playerId, boolean canView, Supplier<ClaimHudPayload> snapshot, Consumer<ClaimHudPayload> send) {
        if (!canView) {
            // Never read or send player data for a denial. Clear once if this session previously received a snapshot.
            if (lastSent.remove(playerId) != null) send.accept(ClaimHudPayload.cleared());
            return;
        }
        var next = snapshot.get();
        if (next.equals(lastSent.get(playerId))) return;
        send.accept(next);
        lastSent.put(playerId, next);
    }

    private static ClaimHudPayload snapshot(ServerPlayer player) {
        UUID id = player.getUUID();
        var key = ClaimKeys.at(player);
        var store = ClaimStorageLifecycle.store().orElse(null);
        var land = store == null || store.unavailable() ? LandHudView.Chip.unavailable()
                : !ClaimStorageLifecycle.ready() ? LandHudView.Chip.waiting()
                : LandHudView.chip(true, store.findCached(key).orElse(null), id, ownedCount(id, store));
        return snapshot(key, land, id, PermissionNodes.check(player, PermissionNodes.CURRENCY_BALANCE),
                CurrencyStorageLifecycle::service);
    }

    static ClaimHudPayload snapshot(ClaimKey key, LandHudView.Chip land, UUID viewer, boolean canReadBalance,
            Supplier<Optional<CurrencyService>> currencies) {
        var currencyState = CurrencyHudState.HIDDEN;
        long balance = 0L;
        if (canReadBalance) {
            var service = currencies.get().orElse(null);
            if (service == null) {
                currencyState = CurrencyHudState.UNAVAILABLE;
            } else {
                var cachedBalance = service.balance(viewer);
                if (cachedBalance.isPresent()) {
                    currencyState = CurrencyHudState.READY;
                    balance = cachedBalance.getAsLong();
                } else {
                    currencyState = service.unavailable() ? CurrencyHudState.UNAVAILABLE : CurrencyHudState.LOADING;
                }
            }
        }
        return new ClaimHudPayload(ClaimMenuProtocol.SIDEBAR_PROTOCOL_VERSION, key.dimension(), key.chunkX(),
                key.chunkZ(), land.status(), land.detail(), land.ownedClaimCount(), currencyState, balance);
    }

    private static int ownedCount(UUID playerId, ClaimStore store) {
        for (Claim claim : store.cachedClaims()) {
            if (claim.owner() instanceof ClaimOwner.Player owner && owner.uuid().equals(playerId)) return 1;
        }
        return 0;
    }
}
