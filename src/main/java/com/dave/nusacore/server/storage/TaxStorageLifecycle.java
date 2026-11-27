package com.dave.nusacore.server.storage;

import com.dave.nusacore.core.storage.StorageResult;
import com.dave.nusacore.core.storage.sqlite.EconomyDatabase;
import com.dave.nusacore.core.storage.sqlite.SqliteTaxRepository;
import com.dave.nusacore.core.tax.TaxConfig;
import com.dave.nusacore.core.tax.TaxRepository;
import com.dave.nusacore.core.tax.TaxRequest;
import com.dave.nusacore.core.tax.TaxService;
import com.dave.nusacore.server.protection.SuspensionRuntime;
import com.dave.nusacore.server.tax.TaxConfigLoader;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * Opens tax storage asynchronously for each server session.
 *
 * <p>The database file is the economy database, shared with the Scrip wallet and the guilds, so paying an invoice is
 * one transaction. The tax schema applies the currency schema first, so either module may open first.
 *
 * <p>The claims themselves stay in their own database. That is a deliberate consequence of the file split, and it is
 * why suspension is published to protection after the financial commit rather than joined across two files.
 */
public final class TaxStorageLifecycle {
    /** The tax tables live in the economy database so a payment can be atomic. */
    public static final String DATABASE_FILE_NAME = EconomyDatabase.FILE_NAME;
    static final String WORKER_THREAD_NAME = "nusacore-tax-storage";

    /** How often the sweep runs: once an hour. A 30-day cycle does not need finer granularity. */
    static final long SWEEP_INTERVAL_TICKS = 20L * 60L * 60L;

    private static long ticks;
    private static final java.util.concurrent.atomic.AtomicBoolean sweepInFlight =
            new java.util.concurrent.atomic.AtomicBoolean();

    private static volatile TaxStorageSession session;
    private static final ExecutorService SESSION_REAPER = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "nusacore-tax-storage-reaper");
        thread.setDaemon(true);
        return thread;
    });

    private TaxStorageLifecycle() {
    }

    public static Path databasePath(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(DATABASE_FILE_NAME);
    }

    /** The service for this session, or empty when storage is not open. */
    public static Optional<TaxService> service() {
        TaxStorageSession current = session;
        return current == null ? Optional.empty() : Optional.of(current.service());
    }

    public static boolean ready() {
        TaxStorageSession current = session;
        return current != null && current.ready();
    }

    public static void install() {
        ServerLifecycleEvents.SERVER_STARTING.register(TaxStorageLifecycle::start);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> close());
        ServerLifecycleEvents.SERVER_STARTED.register(TaxStorageLifecycle::issueDueOnStart);
        ServerTickEvents.END_SERVER_TICK.register(TaxStorageLifecycle::tick);
    }

    /**
     * The periodic sweep: issue what has come due, attempt autodebit, then republish suspension.
     *
     * <p>The work runs on the storage worker thread, never on the tick thread, so no disk access happens in a tick.
     * The tick only counts and submits.
     *
     * <p>Order matters. Issuing first means an invoice that just became due can be paid by autodebit in the same sweep
     * instead of waiting another interval. Republishing last means a claim whose grace expired with no request at all
     * still becomes suspended, which nothing else would notice.
     *
     * <p>A single in-flight flag stops a slow database from queueing sweeps behind each other.
     */
    private static void tick(MinecraftServer server) {
        if (++ticks % SWEEP_INTERVAL_TICKS != 0) {
            return;
        }
        sweep(server);
    }

    /** Runs one sweep. Package-private so a test can drive it without a running tick loop. */
    static void sweep(MinecraftServer server) {
        TaxService service = service().orElse(null);
        if (service == null || !service.ready()) {
            return;
        }
        sweep(service);
    }

    /**
     * The sweep itself, against a service the caller already resolved.
     *
     * @return a future that completes when the sweep has finished, or {@code null} when it did not start
     */
    static java.util.concurrent.CompletableFuture<Void> sweep(TaxService service) {
        if (service == null || !service.ready()) {
            return null;
        }
        if (!sweepInFlight.compareAndSet(false, true)) {
            return null;
        }
        Instant now = service.now();
        return service.apply(new TaxRequest.IssueDue(now))
                .thenCompose(issued -> service.apply(new TaxRequest.RunAutodebit(now)))
                .handle((result, failure) -> {
                    try {
                        service.refreshSuspension();
                        if (failure != null) {
                            LoggerFactory.getLogger("nusacore").warn("Tax sweep failed", failure);
                        } else if (result != null && result.changed() && result.amount() > 0) {
                            LoggerFactory.getLogger("nusacore").info("Tax sweep settled {} invoice(s)",
                                    result.amount());
                        }
                    } finally {
                        sweepInFlight.set(false);
                    }
                    return (Void) null;
                });
    }

    static TaxStorageSession start(Path database, TaxConfig config, MinecraftServer server) {
        reapPreviousSession();
        TaxStorageSession opened;
        try {
            opened = open(Objects.requireNonNull(database, "database"), Objects.requireNonNull(config, "config"),
                    server);
        } catch (RuntimeException failure) {
            LoggerFactory.getLogger("nusacore").error("Tax storage could not be started at {}", database, failure);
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
            LoggerFactory.getLogger("nusacore").error("Tax storage load could not be started at {}",
                    opened.database(), failure);
        }
        return opened;
    }

    private static TaxStorageSession open(Path database, TaxConfig config, MinecraftServer server) {
        SqliteTaxRepository repository =
                SqliteTaxRepository.openAsync(database, java.time.Clock.systemUTC(), WORKER_THREAD_NAME,
                        CurrencyStorageLifecycle::publishCommitted);
        try {
            return new TaxStorageSession(database, repository, config, server, repository.openFuture());
        } catch (RuntimeException | Error failure) {
            reapRepository(repository);
            throw failure;
        }
    }

    private static void start(MinecraftServer server) {
        TaxConfig config = TaxConfigLoader.load(server);
        start(databasePath(server), config, server);
    }

    /**
     * Issues anything that came due while the server was stopped.
     *
     * <p>Runs once the server is started rather than on every tick: the cycle is 30 days, so a scheduler that fired
     * more often than the clock could change the answer would only add load. The request is idempotent, so a restart
     * loop issues nothing new.
     */
    private static void issueDueOnStart(MinecraftServer server) {
        TaxService service = service().orElse(null);
        if (service == null || !service.ready()) {
            return;
        }
        service.apply(new TaxRequest.IssueDue(Instant.now())).whenComplete((result, failure) -> {
            if (failure != null) {
                LoggerFactory.getLogger("nusacore").warn("Tax issuance on start failed", failure);
                return;
            }
            if (result != null && result.changed() && result.amount() > 0) {
                LoggerFactory.getLogger("nusacore").info("Issued {} tax invoice(s); {} claim(s) suspended",
                        result.amount(), SuspensionRuntime.suspended().size());
            }
        });
    }

    static void close() {
        TaxStorageSession current = session;
        session = null;
        if (current != null) current.close();
        SuspensionRuntime.clear();
    }

    private static void report(TaxStorageSession opened,
            StorageResult<TaxRepository.TaxSnapshot> result, Throwable failure) {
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
                    : result == null ? "tax load returned no result" : result.detail();
            LoggerFactory.getLogger("nusacore").error("Tax storage is unavailable at {}: {}", opened.database(),
                    detail);
            reap(opened);
            return;
        }
        if (!opened.config().complete()) {
            LoggerFactory.getLogger("nusacore").warn(
                    "Tax storage is open but no tariff is configured, so nothing will be billed");
        }
        LoggerFactory.getLogger("nusacore").info("Tax storage loaded {} invoice(s), {} suspended claim(s)",
                result.valueOrNull().state().invoices().size(),
                SuspensionRuntime.suspended().size());
    }

    /** A stale session can have a pending worker operation; never drain it on SERVER_STARTING. */
    private static void reapPreviousSession() {
        TaxStorageSession previous = session;
        session = null;
        if (previous != null) reap(previous);
    }

    private static void reap(TaxStorageSession stale) {
        reap(stale::close);
    }

    static void reapRepository(AutoCloseable repository) {
        reap(() -> {
            try {
                repository.close();
            } catch (Exception failure) {
                LoggerFactory.getLogger("nusacore").warn("Could not close failed tax storage repository", failure);
            }
        });
    }

    private static void reap(Runnable close) {
        try {
            SESSION_REAPER.execute(close);
        } catch (RejectedExecutionException stopping) {
            LoggerFactory.getLogger("nusacore").warn("Could not schedule stale tax storage close", stopping);
        }
    }
}
