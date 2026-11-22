package com.dave.nusacore.core.guild;

import com.dave.nusacore.core.storage.StorageFailure;
import com.dave.nusacore.core.storage.StorageResult;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Guild rules over a durable repository, with a committed in-memory view.
 *
 * <p>The view is a single immutable {@link GuildState}. A write is applied by the repository and the resulting state
 * replaces the field, so a reader on the game thread either sees the state before a change or the state after it,
 * never a mixture. Reads never touch storage.
 *
 * <p>Readiness is separate from "no guild": before the initial load finishes, and whenever storage could not be
 * opened or read, every read reports unknown and every write is refused. A guild-less world is only a fact once the
 * load has succeeded, the same rule claims follow.
 *
 * <p>Every request is decided by the repository inside its write transaction, so this class does not pre-check the
 * rules. Its only job is readiness, ordering, and publishing the new state.
 */
public final class GuildService {
    private final GuildRepository repository;
    private final GuildConfig config;
    private final Set<CompletableFuture<?>> accepted = ConcurrentHashMap.newKeySet();
    private final Object stateLock = new Object();
    private volatile GuildState state = GuildState.empty();
    private volatile boolean ready;
    private volatile boolean unavailable;
    private boolean closed;

    public GuildService(GuildRepository repository, GuildConfig config) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.config = Objects.requireNonNull(config, "config");
    }

    /** Loads every guild. Completes after the view is usable. */
    public CompletableFuture<StorageResult<GuildRepository.GuildSnapshot>> load() {
        CompletableFuture<StorageResult<GuildRepository.GuildSnapshot>> future = new CompletableFuture<>();
        CompletableFuture<StorageResult<GuildRepository.GuildSnapshot>> repositoryLoad;
        synchronized (stateLock) {
            if (closed) return failed("guild service is closed");
            if (unavailable) return failed("guild storage is unavailable");
            accepted.add(future);
            try {
                repositoryLoad = repository.loadAll();
            } catch (RuntimeException failure) {
                accepted.remove(future);
                markUnavailable();
                future.complete(StorageResult.failure(StorageFailure.FAILURE, failure.toString()));
                return future;
            }
        }
        try {
            repositoryLoad.whenComplete((result, failure) -> {
                synchronized (stateLock) {
                    if (closed || !accepted.remove(future)) return;
                    if (failure != null) {
                        markUnavailable();
                        future.complete(StorageResult.failure(StorageFailure.FAILURE, failure.toString()));
                        return;
                    }
                    if (!result.ok()) {
                        markUnavailable();
                        future.complete(result);
                        return;
                    }
                    if (!result.valueOrNull().complete()) {
                        markUnavailable();
                        future.complete(StorageResult.failure(StorageFailure.CORRUPT_ROW,
                                "guild snapshot contains unreadable rows"));
                        return;
                    }
                    state = result.valueOrNull().state();
                    unavailable = false;
                    ready = true;
                    future.complete(result);
                }
            });
        } catch (RuntimeException failure) {
            synchronized (stateLock) {
                accepted.remove(future);
                markUnavailable();
            }
            future.complete(StorageResult.failure(StorageFailure.FAILURE, failure.toString()));
        }
        return future;
    }

    /** True when the guild view is loaded and writable. */
    public boolean ready() {
        return ready && !unavailable && !closed;
    }

    /** True when storage failed for this session. */
    public boolean unavailable() {
        return unavailable;
    }

    /** The configured economy settings. */
    public GuildConfig config() {
        return config;
    }

    /** The committed guild of one player, from the cache only. */
    public Optional<Guild> guildOf(UUID player) {
        Objects.requireNonNull(player, "player");
        return ready() ? state.guildOf(player) : Optional.empty();
    }

    /** A committed guild by name, from the cache only. */
    public Optional<Guild> guildByName(String name) {
        Objects.requireNonNull(name, "name");
        return ready() ? state.byName(name) : Optional.empty();
    }

    /** The committed guilds, sorted by name. */
    public List<Guild> guilds() {
        return ready() ? state.guildsByName() : List.of();
    }

    /** The guilds that invited one player, from the cache only. */
    public List<Guild> invitesOf(UUID player) {
        Objects.requireNonNull(player, "player");
        if (!ready()) return List.of();
        return state.invitesOf(player).stream()
                .map(id -> state.guild(id).orElse(null))
                .filter(Objects::nonNull)
                .sorted((first, second) -> first.nameKey().compareTo(second.nameKey()))
                .toList();
    }

    /** Decides and applies one request. The answer is produced only after the durable commit. */
    public CompletableFuture<GuildResult> apply(GuildRequest request) {
        Objects.requireNonNull(request, "request");
        synchronized (stateLock) {
            if (closed || !ready || unavailable) {
                return CompletableFuture.completedFuture(
                        GuildResult.of(GuildResult.Status.NOT_READY, unavailable ? "unavailable" : "loading"));
            }
        }
        CompletableFuture<GuildResult> future = new CompletableFuture<>();
        CompletableFuture<StorageResult<GuildRepository.GuildApplyResult>> repositoryApply;
        try {
            repositoryApply = repository.apply(request);
        } catch (RuntimeException failure) {
            return CompletableFuture.completedFuture(GuildResult.of(GuildResult.Status.STORAGE_ERROR));
        }
        try {
            repositoryApply.whenComplete((result, failure) -> {
                if (failure != null || result == null || result.failed()) {
                    StorageFailure reason = result == null ? null : result.failureOrNull();
                    future.complete(GuildResult.of(reason == StorageFailure.CORRUPT_ROW
                            ? GuildResult.Status.STORAGE_ERROR
                            : GuildResult.Status.STORAGE_ERROR));
                    return;
                }
                GuildRepository.GuildApplyResult applied = result.valueOrNull();
                synchronized (stateLock) {
                    if (!closed) {
                        state = applied.state();
                    }
                }
                future.complete(applied.result());
            });
        } catch (RuntimeException failure) {
            future.complete(GuildResult.of(GuildResult.Status.STORAGE_ERROR));
        }
        return future;
    }

    /** Marks storage unusable for this session. */
    public void markUnavailable() {
        synchronized (stateLock) {
            if (closed) return;
            unavailable = true;
            ready = false;
            state = GuildState.empty();
        }
    }

    /** Closes the repository and makes every later answer unavailable. */
    public void close() {
        synchronized (stateLock) {
            if (closed) return;
            closed = true;
            ready = false;
            unavailable = true;
            state = GuildState.empty();
            for (CompletableFuture<?> future : accepted) {
                completeClosed(future);
            }
            accepted.clear();
        }
        repository.close();
    }

    /** Completes a pending load as closed, whatever its value type. */
    private static void completeClosed(CompletableFuture<?> future) {
        @SuppressWarnings("unchecked")
        CompletableFuture<Object> target = (CompletableFuture<Object>) future;
        target.complete(StorageResult.failure(StorageFailure.CLOSED, "guild service closed"));
    }

    private static <T> CompletableFuture<StorageResult<T>> failed(String detail) {
        return CompletableFuture.completedFuture(StorageResult.failure(StorageFailure.CLOSED, detail));
    }
}
