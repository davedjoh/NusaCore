package com.dave.nusacore.server.storage;

import com.dave.nusacore.core.guild.GuildConfig;
import com.dave.nusacore.core.guild.GuildRepository;
import com.dave.nusacore.core.guild.GuildService;
import com.dave.nusacore.core.storage.StorageResult;
import com.dave.nusacore.core.storage.sqlite.EconomyDatabase;
import com.dave.nusacore.core.storage.sqlite.SqliteGuildRepository;
import com.dave.nusacore.server.guild.GuildConfigLoader;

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
 * Opens guild storage asynchronously for each server session.
 *
 * <p>The database file is the economy database, shared with the Scrip wallet and ledger, so a paid guild creation is
 * one transaction. The guild schema is applied by the repository itself and applies the currency schema first, so
 * either module may open first.
 */
public final class GuildStorageLifecycle {
    /** The guild tables live in the economy database so a purchase can be atomic. */
    public static final String DATABASE_FILE_NAME = EconomyDatabase.FILE_NAME;
    static final String WORKER_THREAD_NAME = "nusacore-guild-storage";
    private static volatile GuildStorageSession session;
    private static final ExecutorService SESSION_REAPER = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "nusacore-guild-storage-reaper");
        thread.setDaemon(true);
        return thread;
    });

    private GuildStorageLifecycle() {
    }

    public static Path databasePath(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(DATABASE_FILE_NAME);
    }

    /** The service for this session, or empty when storage is not open. */
    public static Optional<GuildService> service() {
        GuildStorageSession current = session;
        return current == null ? Optional.empty() : Optional.of(current.service());
    }

    public static boolean ready() {
        GuildStorageSession current = session;
        return current != null && current.ready();
    }

    public static void install() {
        ServerLifecycleEvents.SERVER_STARTING.register(GuildStorageLifecycle::start);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> close());
    }

    static GuildStorageSession start(Path database, GuildConfig config) {
        reapPreviousSession();
        GuildStorageSession opened;
        try {
            opened = open(Objects.requireNonNull(database, "database"), Objects.requireNonNull(config, "config"));
        } catch (RuntimeException failure) {
            LoggerFactory.getLogger("nusacore").error("Guild storage could not be started at {}", database, failure);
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
            LoggerFactory.getLogger("nusacore").error("Guild storage load could not be started at {}",
                    opened.database(), failure);
        }
        return opened;
    }

    private static GuildStorageSession open(Path database, GuildConfig config) {
        SqliteGuildRepository repository =
                SqliteGuildRepository.openAsync(database, config, java.time.Clock.systemUTC(), WORKER_THREAD_NAME,
                        CurrencyStorageLifecycle::publishCommitted);
        try {
            return new GuildStorageSession(database, repository, config, repository.openFuture());
        } catch (RuntimeException | Error failure) {
            reapRepository(repository);
            throw failure;
        }
    }

    private static void start(MinecraftServer server) {
        GuildConfig config = GuildConfigLoader.load(server);
        start(databasePath(server), config);
    }

    static void close() {
        GuildStorageSession current = session;
        session = null;
        if (current != null) current.close();
    }

    private static void report(GuildStorageSession opened,
            StorageResult<GuildRepository.GuildSnapshot> result, Throwable failure) {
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
                    : result == null ? "guild load returned no result" : result.detail();
            LoggerFactory.getLogger("nusacore").error("Guild storage is unavailable at {}: {}", opened.database(),
                    detail);
            reap(opened);
            return;
        }
        LoggerFactory.getLogger("nusacore").info("Guild storage loaded {} guild(s)",
                result.valueOrNull().state().guilds().size());
    }

    /** A stale session can have a pending worker operation; never drain it on SERVER_STARTING. */
    private static void reapPreviousSession() {
        GuildStorageSession previous = session;
        session = null;
        if (previous != null) reap(previous);
    }

    private static void reap(GuildStorageSession stale) {
        reap(stale::close);
    }

    static void reapRepository(AutoCloseable repository) {
        reap(() -> {
            try {
                repository.close();
            } catch (Exception failure) {
                LoggerFactory.getLogger("nusacore").warn("Could not close failed guild storage repository", failure);
            }
        });
    }

    private static void reap(Runnable close) {
        try {
            SESSION_REAPER.execute(close);
        } catch (RejectedExecutionException stopping) {
            LoggerFactory.getLogger("nusacore").warn("Could not schedule stale guild storage close", stopping);
        }
    }
}
