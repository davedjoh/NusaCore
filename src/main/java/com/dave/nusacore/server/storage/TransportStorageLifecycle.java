package com.dave.nusacore.server.storage;

import com.dave.nusacore.core.storage.StorageResult;
import com.dave.nusacore.core.storage.sqlite.EconomyDatabase;
import com.dave.nusacore.core.storage.sqlite.SqliteTransportRepository;
import com.dave.nusacore.core.transport.TransportConfig;
import com.dave.nusacore.core.transport.TransportRepository;
import com.dave.nusacore.core.transport.TransportService;
import com.dave.nusacore.server.transport.TransportConfigLoader;
import com.dave.nusacore.server.transport.TransportRuntime;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * Opens transport storage asynchronously for each server session.
 *
 * <p>The database file is the economy database, shared with the Scrip wallet, so buying a licence is one transaction. The
 * transport schema applies the currency schema first, so either module may open first.
 */
public final class TransportStorageLifecycle {
    /** The licence table lives in the economy database so a purchase can be atomic. */
    public static final String DATABASE_FILE_NAME = EconomyDatabase.FILE_NAME;
    static final String WORKER_THREAD_NAME = "nusacore-transport-storage";
    private static volatile TransportStorageSession session;
    private static final ExecutorService SESSION_REAPER = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "nusacore-transport-storage-reaper");
        thread.setDaemon(true);
        return thread;
    });

    private TransportStorageLifecycle() {
    }

    public static Path databasePath(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(DATABASE_FILE_NAME);
    }

    /** The service for this session, or empty when storage is not open. */
    public static Optional<TransportService> service() {
        TransportStorageSession current = session;
        return current == null ? Optional.empty() : Optional.of(current.service());
    }

    public static boolean ready() {
        TransportStorageSession current = session;
        return current != null && current.ready();
    }

    public static void install() {
        ServerLifecycleEvents.SERVER_STARTING.register(TransportStorageLifecycle::start);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> close());
    }

    static TransportStorageSession start(Path database, TransportConfig config) {
        reapPreviousSession();
        TransportStorageSession opened;
        try {
            opened = open(Objects.requireNonNull(database, "database"), Objects.requireNonNull(config, "config"));
        } catch (RuntimeException failure) {
            LoggerFactory.getLogger("nusacore").error("Transport storage could not be started at {}", database,
                    failure);
            return null;
        }
        if (opened == null) return null;
        session = opened;
        TransportRuntime.install(opened.service());
        try {
            opened.load().whenComplete((result, failure) -> report(opened, result, failure));
        } catch (RuntimeException failure) {
            if (session == opened) session = null;
            TransportRuntime.clear();
            opened.markUnavailable();
            reap(opened);
            LoggerFactory.getLogger("nusacore").error("Transport storage load could not be started at {}",
                    opened.database(), failure);
        }
        return opened;
    }

    private static TransportStorageSession open(Path database, TransportConfig config) {
        SqliteTransportRepository repository =
                SqliteTransportRepository.openAsync(database, java.time.Clock.systemUTC(), WORKER_THREAD_NAME);
        try {
            return new TransportStorageSession(database, repository, config, repository.openFuture());
        } catch (RuntimeException | Error failure) {
            reapRepository(repository);
            throw failure;
        }
    }

    private static void start(MinecraftServer server) {
        TransportConfig config = TransportConfigLoader.load(server);
        start(databasePath(server), config);
    }

    static void close() {
        TransportStorageSession current = session;
        session = null;
        TransportRuntime.clear();
        if (current != null) current.close();
    }

    private static void report(TransportStorageSession opened,
            StorageResult<TransportRepository.TransportSnapshot> result, Throwable failure) {
        if (session != opened) {
            reap(opened);
            return;
        }
        StorageResult<Path> opening = opened.openResult();
        if (failure != null || result == null || result.failed() || opening == null || opening.failed()
                || !opened.ready() || !result.valueOrNull().complete()) {
            opened.markUnavailable();
            String detail = failure != null ? failure.toString()
                    : opening != null && opening.failed() ? opening.detail()
                    : result == null ? "transport load returned no result" : result.detail();
            LoggerFactory.getLogger("nusacore").error("Transport storage is unavailable at {}: {}",
                    opened.database(), detail);
            reap(opened);
            return;
        }
        if (!opened.config().complete()) {
            LoggerFactory.getLogger("nusacore").warn(
                    "Transport storage is open but no licence price is configured, so nothing can be registered");
        }
        LoggerFactory.getLogger("nusacore").info("Transport storage loaded {} licence(s)",
                result.valueOrNull().state().all().size());
    }

    /** A stale session can have a pending worker operation; never drain it on SERVER_STARTING. */
    private static void reapPreviousSession() {
        TransportStorageSession previous = session;
        session = null;
        if (previous != null) reap(previous);
    }

    private static void reap(TransportStorageSession stale) {
        reap(stale::close);
    }

    static void reapRepository(AutoCloseable repository) {
        reap(() -> {
            try {
                repository.close();
            } catch (Exception failure) {
                LoggerFactory.getLogger("nusacore").warn("Could not close failed transport storage repository",
                        failure);
            }
        });
    }

    private static void reap(Runnable close) {
        try {
            SESSION_REAPER.execute(close);
        } catch (RejectedExecutionException stopping) {
            LoggerFactory.getLogger("nusacore").warn("Could not schedule stale transport storage close", stopping);
        }
    }
}
