package com.dave.nusacore.server.storage;

import com.dave.nusacore.core.guild.GuildConfig;
import com.dave.nusacore.core.guild.GuildRepository;
import com.dave.nusacore.core.guild.GuildService;
import com.dave.nusacore.core.storage.StorageResult;

import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicBoolean;

/** One server session for the guild repository and its cache-backed service. */
final class GuildStorageSession {
    private final Path database;
    private final GuildRepository repository;
    private final CompletableFuture<StorageResult<Path>> openFuture;
    private final GuildService service;
    private final CompletableFuture<StorageResult<GuildRepository.GuildSnapshot>> load;
    private volatile StorageResult<GuildRepository.GuildSnapshot> result;
    private volatile Throwable failure;
    private volatile boolean loadFinished;
    private final AtomicBoolean closed = new AtomicBoolean();

    GuildStorageSession(Path database, GuildRepository repository, GuildConfig config,
            CompletableFuture<StorageResult<Path>> openFuture) {
        this.database = Objects.requireNonNull(database, "database");
        this.repository = Objects.requireNonNull(repository, "repository");
        this.openFuture = Objects.requireNonNull(openFuture, "openFuture");
        this.service = new GuildService(repository, Objects.requireNonNull(config, "config"));
        this.load = service.load().whenComplete((loaded, loadFailure) -> {
            result = loaded;
            failure = loadFailure;
            loadFinished = true;
        });
    }

    Path database() { return database; }
    GuildService service() { return service; }
    CompletableFuture<StorageResult<Path>> openFuture() { return openFuture; }
    CompletableFuture<StorageResult<GuildRepository.GuildSnapshot>> load() { return load; }
    StorageResult<GuildRepository.GuildSnapshot> result() { return result; }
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
