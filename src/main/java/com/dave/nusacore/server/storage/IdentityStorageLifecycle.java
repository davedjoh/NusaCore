package com.dave.nusacore.server.storage;

import com.dave.nusacore.core.identity.PlayerIdentityService;
import com.dave.nusacore.core.storage.sqlite.EconomyDatabase;
import com.dave.nusacore.core.storage.sqlite.SqlitePlayerIdentityRepository;
import com.dave.nusacore.server.PlayerNames;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Opens identity storage for each server session and records every join.
 *
 * <p>The join hook is the only writer on the normal path. It runs on the server thread, so it does nothing but hand
 * the record to the identity executor and return: the future's result is cached, never awaited.
 *
 * <p>The database is the economy database, because identity is what the wallet, the ledger and the tax payer all
 * describe. It does not create a foreign key from them; that is a separate, deliberate migration.
 */
public final class IdentityStorageLifecycle {
    /** The identity tables live beside the wallet so one file holds every statement about a player. */
    public static final String DATABASE_FILE_NAME = EconomyDatabase.FILE_NAME;
    static final String WORKER_THREAD_NAME = "nusacore-identity-storage";

    private static volatile Session session;
    /**
     * The NusaID last resolved for each UUID in this server session.
     *
     * <p>The /profile page is a synchronous snapshot built on the server tick, while identity storage answers on its
     * own worker. Recording the join result here is what lets that page name an id without blocking, and a miss is
     * shown as "not recorded yet" instead of guessed.
     */
    private static final java.util.Map<UUID, String> NUSAIDS = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * The picker's copy of the active identities, most recently seen first.
     *
     * <p>The /menu page is built on the server tick, and identity storage answers on its own worker. Refreshing this
     * snapshot after startup and after each join keeps the page's read synchronous, at the price of a list that is
     * accurate to the last join rather than to the millisecond.
     */
    private static volatile java.util.List<com.dave.nusacore.core.identity.PlayerIdentity> RECENT =
            java.util.List.of();

    private IdentityStorageLifecycle() {
    }

    public static Path databasePath(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(DATABASE_FILE_NAME);
    }

    /** The service for this session, or empty when storage is not open. */
    public static Optional<PlayerIdentityService> service() {
        Session current = session;
        return current == null ? Optional.empty() : Optional.of(current.service());
    }

    public static boolean ready() {
        Session current = session;
        return current != null;
    }

    /** The NusaID resolved in this session for a player, or empty while the join record is still landing. */
    public static Optional<String> nusaidOf(UUID player) {
        return player == null ? Optional.empty() : Optional.ofNullable(NUSAIDS.get(player));
    }

    /** The picker's snapshot of active identities, most recently seen first. Never blocks. */
    public static java.util.List<com.dave.nusacore.core.identity.PlayerIdentity> recentIdentities() {
        return RECENT;
    }

    public static void install() {
        ServerLifecycleEvents.SERVER_STARTING.register(IdentityStorageLifecycle::start);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> close());
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> record(handler.getPlayer(), server));
    }

    private static void start(MinecraftServer server) {
        close();
        SqlitePlayerIdentityRepository repository = SqlitePlayerIdentityRepository.openAsync(
                databasePath(server), WORKER_THREAD_NAME);
        session = new Session(repository, new PlayerIdentityService(repository));
        LoggerFactory.getLogger("nusacore").info("Identity storage opened beside the economy database");
        refreshRecent();
    }

    /** Rebuilds the picker's snapshot off the server thread. A failure keeps the previous list. */
    private static void refreshRecent() {
        Session current = session;
        if (current == null) return;
        current.service().recent(PlayerIdentityService.MAX_RECENT).whenComplete((identities, failure) -> {
            if (failure != null) {
                LoggerFactory.getLogger("nusacore").warn("Could not read the recent identities for the picker",
                        failure);
                return;
            }
            if (identities != null) RECENT = java.util.List.copyOf(identities);
        });
    }

    private static void record(ServerPlayer player, MinecraftServer server) {
        Session current = session;
        if (current == null || player == null) return;
        String name = PlayerNames.of(server, player.getUUID());
        if (!PlayerIdentityService.validName(name)) return;
        current.service().onJoin(player.getUUID(), name, Instant.now())
                .whenComplete((identity, failure) -> {
                    if (failure != null) {
                        LoggerFactory.getLogger("nusacore").warn("Could not record the NusaID for {}",
                                player.getUUID(), failure);
                    } else if (identity != null && identity.isPresent()) {
                        NUSAIDS.put(player.getUUID(), identity.get().nusaid());
                        refreshRecent();
                    }
                });
    }

    private static void close() {
        Session current = session;
        session = null;
        NUSAIDS.clear();
        RECENT = java.util.List.of();
        if (current != null) current.repository().close();
    }

    private record Session(SqlitePlayerIdentityRepository repository, PlayerIdentityService service) {
        private Session {
            Objects.requireNonNull(repository, "repository");
            Objects.requireNonNull(service, "service");
        }
    }
}
