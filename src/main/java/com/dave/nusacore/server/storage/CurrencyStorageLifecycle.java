package com.dave.nusacore.server.storage;

import com.dave.nusacore.core.currency.CurrencyBalanceSink;
import com.dave.nusacore.core.currency.CurrencyService;
import com.dave.nusacore.core.storage.StorageResult;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/** Opens Scrip storage asynchronously for each server session. */
public final class CurrencyStorageLifecycle {
    public static final String DATABASE_FILE_NAME = "nusacore-currency.db";
    static final String WORKER_THREAD_NAME = "nusacore-currency-storage";
    static volatile CurrencyStorageOpener opener = CurrencyStorageOpener.sqlite();
    private static volatile CurrencyStorageSession session;
    private static final ExecutorService SESSION_REAPER = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "nusacore-currency-storage-reaper");
        thread.setDaemon(true);
        return thread;
    });

    private CurrencyStorageLifecycle() { }

    public static Path databasePath(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(DATABASE_FILE_NAME);
    }

    public static Optional<CurrencyService> service() {
        CurrencyStorageSession current = session;
        return current == null ? Optional.empty() : Optional.of(current.service());
    }

    /**
     * Reports a wallet balance that another economy module committed in its own transaction, so the cache follows it.
     *
     * <p>The service is resolved when the report arrives, not when the reporting repository opened, because the four
     * modules that share the wallet can outlive one currency session.
     */
    public static void publishCommitted(CurrencyBalanceSink.CommittedBalance committed) {
        CurrencyService service = service().orElse(null);
        if (service != null) service.publishCommitted(committed);
    }

    public static boolean ready() {
        CurrencyStorageSession current = session;
        return current != null && current.ready();
    }

    public static void install() {
        ServerLifecycleEvents.SERVER_STARTING.register(CurrencyStorageLifecycle::start);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> close());
    }

    static CurrencyStorageSession start(Path database, Executor serverThread) {
        reapPreviousSession();
        CurrencyStorageSession opened;
        try {
            opened = opener.open(Objects.requireNonNull(database, "database"), WORKER_THREAD_NAME,
                    Objects.requireNonNull(serverThread, "serverThread"));
        } catch (RuntimeException failure) {
            LoggerFactory.getLogger("nusacore").error("Currency storage could not be started at {}", database, failure);
            return null;
        }
        if (opened == null) return null;
        session = opened;
        try {
            opened.load().whenComplete((result, failure) -> {
                try {
                    serverThread.execute(() -> report(opened, result, failure));
                } catch (RuntimeException stopping) {
                    report(opened, result, failure);
                }
            });
        } catch (RuntimeException failure) {
            if (session == opened) session = null;
            opened.markUnavailable();
            reap(opened);
            LoggerFactory.getLogger("nusacore").error("Scrip storage load could not be started at {}",
                    opened.database(), failure);
        }
        return opened;
    }

    private static void start(MinecraftServer server) {
        start(databasePath(server), server::execute);
    }

    static void close() {
        CurrencyStorageSession current = session;
        session = null;
        if (current != null) current.close();
    }

    private static void report(CurrencyStorageSession opened,
            StorageResult<com.dave.nusacore.core.currency.CurrencyRepository.CurrencySnapshot> result,
            Throwable failure) {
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
                    : result == null ? "currency load returned no result" : result.detail();
            LoggerFactory.getLogger("nusacore").error("Scrip storage is unavailable at {}: {}", opened.database(),
                    detail);
            reap(opened);
            return;
        }
        LoggerFactory.getLogger("nusacore").info("Scrip storage loaded {} wallet(s)",
                result.valueOrNull().balances().size());
    }

    /** A stale session can have a pending worker operation; never drain it on SERVER_STARTING. */
    private static void reapPreviousSession() {
        CurrencyStorageSession previous = session;
        session = null;
        if (previous != null) reap(previous);
    }

    private static void reap(CurrencyStorageSession stale) {
        reap(stale::close);
    }

    static void reapRepository(AutoCloseable repository) {
        reap(() -> {
            try {
                repository.close();
            } catch (Exception failure) {
                LoggerFactory.getLogger("nusacore").warn("Could not close failed currency storage repository",
                        failure);
            }
        });
    }

    private static void reap(Runnable close) {
        try {
            SESSION_REAPER.execute(close);
        } catch (RejectedExecutionException stopping) {
            LoggerFactory.getLogger("nusacore").warn("Could not schedule stale currency storage close", stopping);
        }
    }
}
