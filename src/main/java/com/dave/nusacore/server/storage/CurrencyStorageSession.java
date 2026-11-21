package com.dave.nusacore.server.storage;

import com.dave.nusacore.core.currency.CurrencyRepository;
import com.dave.nusacore.core.currency.CurrencyService;
import com.dave.nusacore.core.storage.StorageResult;
import com.dave.nusacore.core.storage.sqlite.SqliteCurrencyRepository;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

/** One server session for the Scrip repository and cache-backed service. */
final class CurrencyStorageSession {
    private final Path database;
    private final CurrencyRepository repository;
    private final CompletableFuture<StorageResult<Path>> openFuture;
    private final CurrencyService service;
    private final CompletableFuture<StorageResult<CurrencyRepository.CurrencySnapshot>> load;
    private volatile StorageResult<CurrencyRepository.CurrencySnapshot> result;
    private volatile Throwable failure;
    private volatile boolean loadFinished;
    private final AtomicBoolean closed = new AtomicBoolean();

    CurrencyStorageSession(Path database, CurrencyRepository repository,
            CompletableFuture<StorageResult<Path>> openFuture, Executor delivery) {
        this.database = Objects.requireNonNull(database, "database");
        this.repository = Objects.requireNonNull(repository, "repository");
        this.openFuture = Objects.requireNonNull(openFuture, "openFuture");
        this.service = new CurrencyService(repository, delivery);
        this.load = service.load().whenComplete((loaded, loadFailure) -> {
            result = loaded;
            failure = loadFailure;
            loadFinished = true;
        });
    }

    Path database() { return database; }
    CurrencyService service() { return service; }
    CompletableFuture<StorageResult<Path>> openFuture() { return openFuture; }
    CompletableFuture<StorageResult<CurrencyRepository.CurrencySnapshot>> load() { return load; }
    StorageResult<CurrencyRepository.CurrencySnapshot> result() { return result; }
    Throwable failure() { return failure; }

    boolean ready() { return loadFinished && failure == null && result != null && result.ok() && service.ready(); }

    StorageResult<Path> openResult() {
        try { return openFuture.getNow(null); }
        catch (CompletionException | CancellationException unfinished) { return null; }
    }

    void markUnavailable() { service.markUnavailable(); }
    void close() {
        if (closed.compareAndSet(false, true)) service.close();
    }
}
