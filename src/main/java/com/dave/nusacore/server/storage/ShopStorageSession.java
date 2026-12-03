package com.dave.nusacore.server.storage;

import com.dave.nusacore.core.shop.ShopCatalogFile;
import com.dave.nusacore.core.shop.ShopRepository;
import com.dave.nusacore.core.shop.ShopService;
import com.dave.nusacore.core.storage.StorageResult;

import java.nio.file.Path;
import java.time.Clock;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicBoolean;

/** One server session for the shop repository and its cache-backed service. */
final class ShopStorageSession {
    private final Path database;
    private final ShopRepository repository;
    private final ShopCatalogFile catalogFile;
    private final CompletableFuture<StorageResult<Path>> openFuture;
    private final ShopService service;
    private final CompletableFuture<StorageResult<ShopRepository.ShopSnapshot>> load;
    private volatile StorageResult<ShopRepository.ShopSnapshot> result;
    private volatile Throwable failure;
    private volatile boolean loadFinished;
    private final AtomicBoolean closed = new AtomicBoolean();

    ShopStorageSession(Path database, ShopRepository repository, ShopCatalogFile catalogFile,
            CompletableFuture<StorageResult<Path>> openFuture) {
        this.database = Objects.requireNonNull(database, "database");
        this.repository = Objects.requireNonNull(repository, "repository");
        this.catalogFile = catalogFile;
        this.openFuture = Objects.requireNonNull(openFuture, "openFuture");
        this.service = new ShopService(repository,
                catalogFile == null ? null : catalogFile.config().configured().orElse(null), Clock.systemUTC());
        this.load = service.load().whenComplete((loaded, loadFailure) -> {
            result = loaded;
            failure = loadFailure;
            loadFinished = true;
        });
    }

    Path database() { return database; }
    ShopCatalogFile catalogFile() { return catalogFile; }
    ShopService service() { return service; }
    CompletableFuture<StorageResult<Path>> openFuture() { return openFuture; }
    CompletableFuture<StorageResult<ShopRepository.ShopSnapshot>> load() { return load; }
    StorageResult<ShopRepository.ShopSnapshot> result() { return result; }
    Throwable failure() { return failure; }

    /** How many stored price rows this session holds, for the startup line. */
    int priceRows() {
        StorageResult<ShopRepository.ShopSnapshot> snapshot = result;
        if (snapshot == null || !snapshot.ok()) return 0;
        return snapshot.valueOrNull().prices().size();
    }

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
        }
    }
}
