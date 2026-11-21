package com.dave.nusacore.core.currency;

import com.dave.nusacore.core.storage.StorageFailure;
import com.dave.nusacore.core.storage.StorageResult;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

/** Server-authoritative Scrip wallet over a durable, idempotent repository. */
public final class CurrencyService {
    private final CurrencyRepository repository;
    private final Executor serverThread;
    private final Map<UUID, Long> balances = new ConcurrentHashMap<>();
    private final Set<CompletableFuture<?>> accepted = ConcurrentHashMap.newKeySet();
    private final Object stateLock = new Object();
    private volatile boolean ready;
    private volatile boolean unavailable;
    private boolean closed;

    public CurrencyService(CurrencyRepository repository, Executor serverThread) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.serverThread = Objects.requireNonNull(serverThread, "serverThread");
    }

    public CompletableFuture<StorageResult<CurrencyRepository.CurrencySnapshot>> load() {
        CompletableFuture<StorageResult<CurrencyRepository.CurrencySnapshot>> future = new CompletableFuture<>();
        CompletableFuture<StorageResult<CurrencyRepository.CurrencySnapshot>> repositoryLoad;
        synchronized (stateLock) {
            if (closed) return closedFuture("currency service is closed");
            if (unavailable) return failedFuture(StorageFailure.NOT_READY, "currency storage is unavailable");
            accepted.add(future);
            try {
                repositoryLoad = repository.loadAll();
            } catch (RuntimeException failure) {
                accepted.remove(future);
                unavailable = true;
                ready = false;
                balances.clear();
                failRaw(future, StorageFailure.FAILURE, failure.toString());
                return future;
            }
        }
        try {
            repositoryLoad.whenComplete((result, failure) -> {
                if (failure != null) {
                    failLoad(future, StorageFailure.FAILURE, failure.toString());
                } else if (!result.ok()) {
                    unavailableLoad(future, result);
                } else if (!result.valueOrNull().complete()) {
                    failLoad(future, StorageFailure.FAILURE, "currency snapshot contains unreadable wallet rows");
                } else {
                    activate(future, () -> {
                        if (unavailable) {
                            completeRaw(future, StorageResult.failure(StorageFailure.NOT_READY,
                                    "currency storage became unavailable before load activation"));
                            accepted.remove(future);
                            return;
                        }
                        balances.clear();
                        balances.putAll(result.valueOrNull().balances());
                        unavailable = false;
                        ready = true;
                        complete(future, result);
                    });
                }
            });
        } catch (RuntimeException failure) {
            failLoad(future, StorageFailure.FAILURE, failure.toString());
        }
        return future;
    }

    public boolean ready() { return ready && !unavailable && !closed; }
    public boolean unavailable() { return unavailable; }

    public void markUnavailable() {
        synchronized (stateLock) {
            if (closed) return;
            unavailable = true;
            ready = false;
            balances.clear();
        }
    }

    /** Cache-only balance read. An absent player has a zero balance once storage is ready. */
    public OptionalLong balance(UUID playerId) {
        Objects.requireNonNull(playerId, "playerId");
        synchronized (stateLock) {
            if (closed || !ready || unavailable) return OptionalLong.empty();
            return OptionalLong.of(balances.getOrDefault(playerId, 0L));
        }
    }

    public CompletableFuture<StorageResult<CurrencyMutationResult>> apply(CurrencyMutation mutation) {
        Objects.requireNonNull(mutation, "mutation");
        CompletableFuture<StorageResult<CurrencyMutationResult>> future = new CompletableFuture<>();
        CompletableFuture<StorageResult<CurrencyMutationResult>> repositoryApply;
        synchronized (stateLock) {
            if (closed) return closedFuture("currency service is closed");
            if (!ready || unavailable) {
                return CompletableFuture.completedFuture(StorageResult.failure(StorageFailure.NOT_READY,
                        unavailable ? "currency storage is unavailable" : "currency storage is loading"));
            }
            accepted.add(future);
            try {
                repositoryApply = repository.apply(mutation);
            } catch (RuntimeException failure) {
                accepted.remove(future);
                failRaw(future, StorageFailure.FAILURE, failure.toString());
                return future;
            }
        }
        try {
            repositoryApply.whenComplete((result, failure) -> {
                if (failure != null) {
                    fail(future, StorageFailure.FAILURE, failure.toString());
                } else if (!result.ok()) {
                    complete(future, result);
                } else if (result.valueOrNull().changed()) {
                    CurrencyMutationResult outcome = result.valueOrNull();
                    activate(future, () -> {
                        balances.put(mutation.playerId(), outcome.balanceAfter());
                        complete(future, result);
                    });
                } else {
                    complete(future, result);
                }
            });
        } catch (RuntimeException failure) {
            fail(future, StorageFailure.FAILURE, failure.toString());
        }
        return future;
    }

    public CompletableFuture<StorageResult<CurrencyMutationResult>> change(
            UUID operationId, UUID playerId, long delta, CurrencyReason reason, String reference) {
        return apply(new CurrencyMutation(operationId, playerId, delta, reason, reference, Instant.now()));
    }

    public void close() {
        synchronized (stateLock) {
            if (closed) return;
            closed = true;
            ready = false;
            unavailable = true;
            balances.clear();
            for (CompletableFuture<?> future : accepted) {
                failRaw(future, StorageFailure.CLOSED,
                        "currency service closed; a durable write outcome may be unknown");
            }
            accepted.clear();
        }
        repository.close();
    }

    private void activate(CompletableFuture<?> future, Runnable task) {
        synchronized (stateLock) {
            if (closed || !accepted.contains(future)) return;
            if (unavailable) {
                accepted.remove(future);
                failRaw(future, StorageFailure.NOT_READY, "currency storage became unavailable before activation");
                return;
            }
        }
        try {
            serverThread.execute(() -> {
                synchronized (stateLock) {
                    if (closed || !accepted.contains(future)) return;
                    try {
                        task.run();
                    } catch (RuntimeException failure) {
                        failRaw(future, StorageFailure.FAILURE, failure.toString());
                    }
                }
            });
        } catch (RejectedExecutionException stopping) {
            fail(future, StorageFailure.CLOSED, stopping.toString());
        }
    }

    private void unavailableLoad(CompletableFuture<StorageResult<CurrencyRepository.CurrencySnapshot>> future,
            StorageResult<CurrencyRepository.CurrencySnapshot> result) {
        synchronized (stateLock) {
            if (closed || !accepted.remove(future)) return;
            unavailable = true;
            ready = false;
            balances.clear();
            future.complete(result);
        }
    }

    private void failLoad(CompletableFuture<StorageResult<CurrencyRepository.CurrencySnapshot>> future,
            StorageFailure failure, String detail) {
        synchronized (stateLock) {
            if (closed || !accepted.remove(future)) return;
            unavailable = true;
            ready = false;
            balances.clear();
            failRaw(future, failure, detail);
        }
    }

    private void complete(CompletableFuture<?> future, StorageResult<?> result) {
        synchronized (stateLock) {
            if (closed || !accepted.remove(future)) return;
            completeRaw(future, result);
        }
    }

    private void fail(CompletableFuture<?> future, StorageFailure failure, String detail) {
        synchronized (stateLock) {
            if (closed || !accepted.remove(future)) return;
            failRaw(future, failure, detail);
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> void completeRaw(CompletableFuture<?> future, StorageResult<?> result) {
        ((CompletableFuture<StorageResult<T>>) future).complete((StorageResult<T>) result);
    }

    @SuppressWarnings("unchecked")
    private static void failRaw(CompletableFuture<?> future, StorageFailure failure, String detail) {
        ((CompletableFuture<StorageResult<Object>>) future).complete(StorageResult.failure(failure, detail));
    }

    private static <T> CompletableFuture<StorageResult<T>> closedFuture(String detail) {
        return CompletableFuture.completedFuture(StorageResult.failure(StorageFailure.CLOSED, detail));
    }

    private static <T> CompletableFuture<StorageResult<T>> failedFuture(StorageFailure failure, String detail) {
        return CompletableFuture.completedFuture(StorageResult.failure(failure, detail));
    }
}
