package com.dave.nusacore.server.storage;

import com.dave.nusacore.core.storage.StorageResult;
import com.dave.nusacore.core.transport.TransportConfig;
import com.dave.nusacore.core.transport.TransportPolicy;
import com.dave.nusacore.core.transport.TransportRepository;
import com.dave.nusacore.core.transport.TransportService;

import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicBoolean;

/** One server session for the transport repository and its cache-backed service. */
final class TransportStorageSession {
    private final Path database;
    private final TransportRepository repository;
    private final TransportConfig config;
    private final CompletableFuture<StorageResult<Path>> openFuture;
    private final TransportService service;
    private final CompletableFuture<StorageResult<TransportRepository.TransportSnapshot>> load;
    private volatile StorageResult<TransportRepository.TransportSnapshot> result;
    private volatile Throwable failure;
    private volatile boolean loadFinished;
    private final AtomicBoolean closed = new AtomicBoolean();

    TransportStorageSession(Path database, TransportRepository repository, TransportConfig config,
            CompletableFuture<StorageResult<Path>> openFuture) {
        this.database = Objects.requireNonNull(database, "database");
        this.repository = Objects.requireNonNull(repository, "repository");
        this.config = Objects.requireNonNull(config, "config");
        this.openFuture = Objects.requireNonNull(openFuture, "openFuture");
        TransportPolicy policy = config.policy().orElse(TransportPolicy.none());
        this.service = new TransportService(repository, () -> policy);
        this.load = service.load().whenComplete((loaded, loadFailure) -> {
            result = loaded;
            failure = loadFailure;
            loadFinished = true;
        });
    }

    Path database() { return database; }
    TransportConfig config() { return config; }
    TransportService service() { return service; }
    CompletableFuture<StorageResult<Path>> openFuture() { return openFuture; }
    CompletableFuture<StorageResult<TransportRepository.TransportSnapshot>> load() { return load; }
    StorageResult<TransportRepository.TransportSnapshot> result() { return result; }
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
        if (closed.compareAndSet(false, true)) service.close();
    }
}
