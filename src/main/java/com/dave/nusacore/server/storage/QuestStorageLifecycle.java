package com.dave.nusacore.server.storage;

import com.dave.nusacore.core.quest.QuestRepository;
import com.dave.nusacore.core.quest.QuestService;
import com.dave.nusacore.core.storage.StorageResult;
import com.dave.nusacore.core.storage.sqlite.EconomyDatabase;
import com.dave.nusacore.core.storage.sqlite.SqliteQuestRepository;
import com.dave.nusacore.server.quest.QuestConfigLoader;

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
import java.util.function.Consumer;

/**
 * Opens quest storage asynchronously for each server session.
 *
 * <p>The database file is the economy database, shared with the Scrip wallet and the guilds, so a completion that pays
 * Scrip, adds GP, and records progress is one transaction. The quest schema applies the guild and currency schemas
 * first, so either module may open first.
 */
public final class QuestStorageLifecycle {
    /** The quest tables live in the economy database so a completion can be atomic. */
    public static final String DATABASE_FILE_NAME = EconomyDatabase.FILE_NAME;
    static final String WORKER_THREAD_NAME = "nusacore-quest-storage";
    private static volatile QuestStorageSession session;
    private static final ExecutorService SESSION_REAPER = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "nusacore-quest-storage-reaper");
        thread.setDaemon(true);
        return thread;
    });

    private QuestStorageLifecycle() {
    }

    public static Path databasePath(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(DATABASE_FILE_NAME);
    }

    /** The service for this session, or empty when storage is not open. */
    public static Optional<QuestService> service() {
        QuestStorageSession current = session;
        return current == null ? Optional.empty() : Optional.of(current.service());
    }

    public static boolean ready() {
        QuestStorageSession current = session;
        return current != null && current.ready();
    }

    public static void install() {
        ServerLifecycleEvents.SERVER_STARTING.register(QuestStorageLifecycle::start);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> close());
    }

    static QuestStorageSession start(Path database) {
        return start(database, null);
    }

    /**
     * Opens storage and, once the initial load succeeds, runs {@code onLoaded} with the ready service.
     *
     * <p>The callback exists for the quest config: it must not apply definitions before the database has been read,
     * and it must not block the server-starting thread waiting for that read.
     */
    static QuestStorageSession start(Path database, Consumer<QuestService> onLoaded) {
        reapPreviousSession();
        QuestStorageSession opened;
        try {
            opened = open(Objects.requireNonNull(database, "database"));
        } catch (RuntimeException failure) {
            LoggerFactory.getLogger("nusacore").error("Quest storage could not be started at {}", database, failure);
            return null;
        }
        if (opened == null) return null;
        session = opened;
        try {
            opened.load().whenComplete((result, failure) -> {
                if (report(opened, result, failure) && onLoaded != null) {
                    onLoaded.accept(opened.service());
                }
            });
        } catch (RuntimeException failure) {
            if (session == opened) session = null;
            opened.markUnavailable();
            reap(opened);
            LoggerFactory.getLogger("nusacore").error("Quest storage load could not be started at {}",
                    opened.database(), failure);
        }
        return opened;
    }

    private static QuestStorageSession open(Path database) {
        SqliteQuestRepository repository =
                SqliteQuestRepository.openAsync(database, java.time.Clock.systemUTC(), WORKER_THREAD_NAME,
                        CurrencyStorageLifecycle::publishCommitted);
        try {
            return new QuestStorageSession(database, repository, repository.openFuture());
        } catch (RuntimeException | Error failure) {
            reapRepository(repository);
            throw failure;
        }
    }

    private static void start(MinecraftServer server) {
        start(databasePath(server), service -> QuestConfigLoader.load(server, service));
    }

    static void close() {
        QuestStorageSession current = session;
        session = null;
        if (current != null) current.close();
    }

    private static boolean report(QuestStorageSession opened,
            StorageResult<QuestRepository.QuestSnapshot> result, Throwable failure) {
        if (session != opened) {
            reap(opened);
            return false;
        }
        StorageResult<Path> opening = opened.openResult();
        if (failure != null || result == null || result.failed() || opening == null || opening.failed()
                || !opened.ready() || !result.valueOrNull().complete()) {
            opened.markUnavailable();
            String detail = failure != null ? failure.toString()
                    : opening != null && opening.failed() ? opening.detail()
                    : result == null ? "quest load returned no result" : result.detail();
            LoggerFactory.getLogger("nusacore").error("Quest storage is unavailable at {}: {}", opened.database(),
                    detail);
            reap(opened);
            return false;
        }
        LoggerFactory.getLogger("nusacore").info("Quest storage loaded {} quest(s)",
                result.valueOrNull().state().definitions().size());
        return true;
    }

    /** A stale session can have a pending worker operation; never drain it on SERVER_STARTING. */
    private static void reapPreviousSession() {
        QuestStorageSession previous = session;
        session = null;
        if (previous != null) reap(previous);
    }

    private static void reap(QuestStorageSession stale) {
        reap(stale::close);
    }

    static void reapRepository(AutoCloseable repository) {
        reap(() -> {
            try {
                repository.close();
            } catch (Exception failure) {
                LoggerFactory.getLogger("nusacore").warn("Could not close failed quest storage repository", failure);
            }
        });
    }

    private static void reap(Runnable close) {
        try {
            SESSION_REAPER.execute(close);
        } catch (RejectedExecutionException stopping) {
            LoggerFactory.getLogger("nusacore").warn("Could not schedule stale quest storage close", stopping);
        }
    }
}
