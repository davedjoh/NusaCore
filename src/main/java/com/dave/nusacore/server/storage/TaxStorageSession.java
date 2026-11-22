package com.dave.nusacore.server.storage;

import com.dave.nusacore.core.storage.StorageResult;
import com.dave.nusacore.core.tax.TaxConfig;
import com.dave.nusacore.core.tax.TaxPolicy;
import com.dave.nusacore.core.tax.TaxRepository;
import com.dave.nusacore.core.tax.TaxService;
import com.dave.nusacore.server.protection.SuspensionRuntime;
import com.dave.nusacore.server.tax.TaxCandidateSource;

import net.minecraft.server.MinecraftServer;

import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicBoolean;

/** One server session for the tax repository and its cache-backed service. */
final class TaxStorageSession {
    private final Path database;
    private final TaxRepository repository;
    private final TaxConfig config;
    private final CompletableFuture<StorageResult<Path>> openFuture;
    private final TaxService service;
    private final CompletableFuture<StorageResult<TaxRepository.TaxSnapshot>> load;
    private volatile StorageResult<TaxRepository.TaxSnapshot> result;
    private volatile Throwable failure;
    private volatile boolean loadFinished;
    private final AtomicBoolean closed = new AtomicBoolean();

    TaxStorageSession(Path database, TaxRepository repository, TaxConfig config, MinecraftServer server,
            CompletableFuture<StorageResult<Path>> openFuture) {
        this.database = Objects.requireNonNull(database, "database");
        this.repository = Objects.requireNonNull(repository, "repository");
        this.config = Objects.requireNonNull(config, "config");
        this.openFuture = Objects.requireNonNull(openFuture, "openFuture");
        TaxPolicy policy = config.policy().orElse(TaxPolicy.none());
        this.service = new TaxService(
                repository,
                () -> policy,
                () -> TaxCandidateSource.collect(server),
                SuspensionRuntime::publish);
        this.load = service.load().whenComplete((loaded, loadFailure) -> {
            result = loaded;
            failure = loadFailure;
            loadFinished = true;
        });
    }

    Path database() { return database; }
    TaxConfig config() { return config; }
    TaxService service() { return service; }
    CompletableFuture<StorageResult<Path>> openFuture() { return openFuture; }
    CompletableFuture<StorageResult<TaxRepository.TaxSnapshot>> load() { return load; }
    StorageResult<TaxRepository.TaxSnapshot> result() { return result; }
    Throwable failure() { return failure; }

    boolean ready() {
        return loadFinished && failure == null && result != null && result.ok() && service.ready();
    }

    StorageResult<Path> openResult() {
        try { return openFuture.getNow(null); }
        catch (CompletionException | CancellationException unfinished) { return null; }
    }

    void markUnavailable() { service.markUnavailable(); }

    void close() {
        if (closed.compareAndSet(false, true)) {
            service.close();
            SuspensionRuntime.clear();
        }
    }
}
