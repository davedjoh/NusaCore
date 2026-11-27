package com.dave.nusacore.server.storage;

import com.dave.nusacore.core.shop.ShopConfig;
import com.dave.nusacore.core.shop.ShopService;
import com.dave.nusacore.core.storage.StorageResult;
import com.dave.nusacore.core.storage.sqlite.EconomyDatabase;
import com.dave.nusacore.core.storage.sqlite.SqliteShopRepository;
import com.dave.nusacore.server.shop.ShopConfigLoader;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.time.Clock;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Opens shop storage asynchronously for each server session.
 *
 * <p>The database file is the economy database, shared with the Scrip wallet, the guilds, and tax, so a sale is one
 * transaction: the credit, the ledger row, and the seller's new price. The claims stay in their own file; the shop
 * never reads them.
 *
 * <p>There is no periodic sweep. A price recovers because it is derived from the instant it was last raised, so the
 * passage of time needs no tick, no scheduled task, and no write.
 */
public final class ShopStorageLifecycle {
    /** The shop tables live in the economy database so a sale can be atomic. */
    public static final String DATABASE_FILE_NAME = EconomyDatabase.FILE_NAME;
    static final String WORKER_THREAD_NAME = "nusacore-shop-storage";

    private static volatile ShopStorageSession session;
    private static final ExecutorService SESSION_REAPER = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "nusacore-shop-storage-reaper");
        thread.setDaemon(true);
        return thread;
    });

    private ShopStorageLifecycle() {
    }

    public static Path databasePath(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(DATABASE_FILE_NAME);
    }

    /** The service for this session, or empty when storage is not open. */
    public static Optional<ShopService> service() {
        ShopStorageSession current = session;
        return current == null ? Optional.empty() : Optional.of(current.service());
    }

    public static boolean ready() {
        ShopStorageSession current = session;
        return current != null && current.ready();
    }

    public static void install() {
        ServerLifecycleEvents.SERVER_STARTING.register(ShopStorageLifecycle::start);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> close());
    }

    static ShopStorageSession start(Path database, ShopConfig config, MinecraftServer server) {
        reapPreviousSession();
        ShopStorageSession opened;
        try {
            opened = open(Objects.requireNonNull(database, "database"), Objects.requireNonNull(config, "config"),
                    server);
        } catch (RuntimeException failure) {
            LoggerFactory.getLogger("nusacore").error("Shop storage could not be started at {}", database, failure);
            return null;
        }
        if (opened == null) return null;
        session = opened;
        try {
            opened.load().whenComplete((result, failure) -> report(opened, result, failure));
        } catch (RuntimeException failure) {
            if (session == opened) session = null;
            opened.markUnavailable();
            reap(opened);
            LoggerFactory.getLogger("nusacore").error("Shop storage load could not be started at {}",
                    opened.database(), failure);
        }
        return opened;
    }

    private static ShopStorageSession open(Path database, ShopConfig config, MinecraftServer server) {
        SqliteShopRepository repository = SqliteShopRepository.openAsync(database, WORKER_THREAD_NAME,
                CurrencyStorageLifecycle::publishCommitted);
        try {
            return new ShopStorageSession(database, repository, config, repository.openFuture());
        } catch (RuntimeException | Error failure) {
            repository.close();
            throw failure;
        }
    }

    private static void start(MinecraftServer server) {
        ShopConfig config = ShopConfigLoader.load(server);
        start(databasePath(server), config, server);
    }

    private static void report(ShopStorageSession session, StorageResult<?> result, Throwable failure) {
        var logger = LoggerFactory.getLogger("nusacore");
        if (failure != null) {
            session.markUnavailable();
            logger.error("Shop storage could not be loaded from {}", session.database(), failure);
            return;
        }
        if (result == null || !result.ok()) {
            session.markUnavailable();
            logger.error("Shop storage is unavailable at {}: {}", session.database(),
                    result == null ? "no result" : result.detail());
            return;
        }
        logger.info("Shop storage is ready: {} stored price row(s)", session.priceRows());
    }

    private static void close() {
        ShopStorageSession current = session;
        session = null;
        if (current != null) {
            reap(current);
        }
    }

    private static void reapPreviousSession() {
        ShopStorageSession current = session;
        session = null;
        if (current != null) {
            reap(current);
        }
    }

    /** Closes on a separate thread, because closing waits for the worker that may be completing a write. */
    private static void reap(ShopStorageSession session) {
        try {
            SESSION_REAPER.execute(session::close);
        } catch (RuntimeException rejected) {
            session.close();
        }
    }
}
