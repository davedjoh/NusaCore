package com.dave.nusacore.core.transport;

import com.dave.nusacore.core.storage.StorageFailure;
import com.dave.nusacore.core.storage.StorageResult;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Transport rules over a durable repository, with a committed in-memory view.
 *
 * <p>The view is a single immutable {@link TransportState}. A write is applied by the repository and the resulting state
 * replaces the field, so protection — which asks on every damage and interaction event — either sees the state before a
 * change or the state after it, never a mixture. Reads never touch storage.
 *
 * <p>Readiness follows the same rule as every other module: before the initial load finishes, and whenever storage could
 * not be opened or read, every read reports unknown and every write is refused. Protection answers "not owned by
 * another player" while unready, which is the fail-open direction — and that is deliberate: a storage failure must not
 * make every horse in the world untouchable, because that would be a worse failure than losing protection for a few
 * seconds.
 */
public final class TransportService {
    private final TransportRepository repository;
    private final Supplier<TransportPolicy> policy;
    private final java.util.Set<CompletableFuture<?>> accepted = ConcurrentHashMap.newKeySet();
    private final Object stateLock = new Object();
    private volatile TransportState state = TransportState.empty();
    private volatile boolean ready;
    private volatile boolean unavailable;
    private boolean closed;

    public TransportService(TransportRepository repository, Supplier<TransportPolicy> policy) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.policy = Objects.requireNonNull(policy, "policy");
    }

    /** Loads every registration. Completes after the view is usable. */
    public CompletableFuture<StorageResult<TransportRepository.TransportSnapshot>> load() {
        CompletableFuture<StorageResult<TransportRepository.TransportSnapshot>> future = new CompletableFuture<>();
        CompletableFuture<StorageResult<TransportRepository.TransportSnapshot>> repositoryLoad;
        synchronized (stateLock) {
            if (closed) return failed("transport service is closed");
            if (unavailable) return failed("transport storage is unavailable");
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
                                "transport snapshot contains unreadable rows"));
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

    /** True when the view is loaded and writable. */
    public boolean ready() {
        return ready && !unavailable && !closed;
    }

    /** True when storage failed for this session. */
    public boolean unavailable() {
        return unavailable;
    }

    /** The configured licence terms. */
    public TransportPolicy policy() {
        return policy.get();
    }

    /** One registration, from the cache only. */
    public Optional<TransportRegistration> registration(UUID entityId) {
        Objects.requireNonNull(entityId, "entityId");
        return ready() ? state.of(entityId) : Optional.empty();
    }

    /** Every animal one player has registered, oldest first. */
    public List<TransportRegistration> registrationsOf(UUID owner) {
        Objects.requireNonNull(owner, "owner");
        return ready() ? state.ofOwner(owner) : List.of();
    }

    /** How many animals one player has registered. */
    public int countOf(UUID owner) {
        Objects.requireNonNull(owner, "owner");
        return ready() ? state.countOfOwner(owner) : 0;
    }

    /**
     * True when this entity is registered to somebody other than {@code player}.
     *
     * <p>This is the question protection asks. It answers false while the view is not ready, so a storage failure
     * cannot make every animal in the world untouchable.
     */
    public boolean ownedByAnother(UUID entityId, UUID player) {
        if (!ready()) {
            return false;
        }
        return state.belongsToSomeoneElse(entityId, player);
    }

    /** Decides and applies one request. The answer is produced only after the durable commit. */
    public CompletableFuture<TransportResult> apply(TransportRequest request) {
        Objects.requireNonNull(request, "request");
        synchronized (stateLock) {
            if (closed || !ready || unavailable) {
                return CompletableFuture.completedFuture(
                        TransportResult.of(TransportResult.Status.NOT_READY, unavailable ? "unavailable" : "loading"));
            }
        }
        CompletableFuture<TransportResult> future = new CompletableFuture<>();
        CompletableFuture<StorageResult<TransportRepository.TransportApplyResult>> repositoryApply;
        try {
            repositoryApply = repository.apply(request, policy.get());
        } catch (RuntimeException failure) {
            return CompletableFuture.completedFuture(TransportResult.of(TransportResult.Status.STORAGE_ERROR));
        }
        try {
            repositoryApply.whenComplete((result, failure) -> {
                if (failure != null || result == null || result.failed()) {
                    future.complete(TransportResult.of(TransportResult.Status.STORAGE_ERROR));
                    return;
                }
                TransportRepository.TransportApplyResult applied = result.valueOrNull();
                synchronized (stateLock) {
                    if (!closed) {
                        state = applied.state();
                    }
                }
                future.complete(applied.result());
            });
        } catch (RuntimeException failure) {
            future.complete(TransportResult.of(TransportResult.Status.STORAGE_ERROR));
        }
        return future;
    }

    /** Marks storage unusable for this session. */
    public void markUnavailable() {
        synchronized (stateLock) {
            if (closed) return;
            unavailable = true;
            ready = false;
            state = TransportState.empty();
        }
    }

    /** Closes the repository and makes every later answer unavailable. */
    public void close() {
        synchronized (stateLock) {
            if (closed) return;
            closed = true;
            ready = false;
            unavailable = true;
            state = TransportState.empty();
            for (CompletableFuture<?> future : accepted) {
                completeClosed(future);
            }
            accepted.clear();
        }
        repository.close();
    }

    private static void completeClosed(CompletableFuture<?> future) {
        @SuppressWarnings("unchecked")
        CompletableFuture<Object> target = (CompletableFuture<Object>) future;
        target.complete(StorageResult.failure(StorageFailure.CLOSED, "transport service closed"));
    }

    private static <T> CompletableFuture<StorageResult<T>> failed(String detail) {
        return CompletableFuture.completedFuture(StorageResult.failure(StorageFailure.CLOSED, detail));
    }
}
