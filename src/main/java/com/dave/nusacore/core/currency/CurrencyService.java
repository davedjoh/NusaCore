package com.dave.nusacore.core.currency;

import com.dave.nusacore.core.currency.CurrencyBalanceSink.CommittedBalance;
import com.dave.nusacore.core.storage.StorageFailure;
import com.dave.nusacore.core.storage.StorageResult;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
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
    /** The ledger row behind each cached balance, so a publish that lost the race cannot undo a newer one. */
    private final Map<UUID, Long> ledgerIds = new ConcurrentHashMap<>();
    /** Commits that arrived while the snapshot was being read; applied once it is in place. */
    private final Map<UUID, CommittedBalance> duringLoad = new HashMap<>();
    /**
     * The highest ledger row the loaded snapshot can already reflect. Anything at or below it is in the snapshot, so
     * applying a buffered report from it afterwards would roll a wallet back.
     */
    private long snapshotWatermark;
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
                        ledgerIds.clear();
                        snapshotWatermark = result.valueOrNull().lastLedgerId();
                        unavailable = false;
                        ready = true;
                        // A module could have committed a wallet leg between the snapshot read and this activation.
                        // Those commits are newer than the snapshot, so they go on top of it.
                        for (CommittedBalance committed : duringLoad.values()) publishLocked(committed);
                        duringLoad.clear();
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
            ledgerIds.clear();
            snapshotWatermark = 0L;
            duringLoad.clear();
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

    /** A copy of every cached wallet, for read-only monitoring. Empty while storage is not ready. */
    public Optional<Map<UUID, Long>> wallets() {
        synchronized (stateLock) {
            if (closed || !ready || unavailable) return Optional.empty();
            return Optional.of(Map.copyOf(balances));
        }
    }

    /**
     * Reads per-reason ledger totals since an instant. This is monitoring only: it never writes and never changes a
     * cached balance, so a report cannot disagree with the wallets it is printed beside.
     */
    public CompletableFuture<StorageResult<List<CurrencyRepository.ReasonTotal>>> reasonTotals(Instant since) {
        Objects.requireNonNull(since, "since");
        synchronized (stateLock) {
            if (closed) return closedFuture("currency service is closed");
            if (!ready || unavailable) {
                return CompletableFuture.completedFuture(StorageResult.failure(StorageFailure.NOT_READY,
                        unavailable ? "currency storage is unavailable" : "currency storage is loading"));
            }
        }
        try {
            return repository.reasonTotals(since);
        } catch (RuntimeException failure) {
            return failedFuture(StorageFailure.FAILURE, failure.toString());
        }
    }

    /** Writes one daily snapshot through the same ready gate as every other read and write. */
    public CompletableFuture<StorageResult<Integer>> recordPlayerDay(CurrencyRepository.PlayerDay row) {
        Objects.requireNonNull(row, "row");
        synchronized (stateLock) {
            if (closed) return closedFuture("currency service is closed");
            if (!ready || unavailable) {
                return CompletableFuture.completedFuture(StorageResult.failure(StorageFailure.NOT_READY,
                        unavailable ? "currency storage is unavailable" : "currency storage is loading"));
            }
        }
        try {
            return repository.recordPlayerDay(row);
        } catch (RuntimeException failure) {
            return failedFuture(StorageFailure.FAILURE, failure.toString());
        }
    }

    /** Reads daily snapshots since a date. Monitoring only; nothing is mutated. */
    public CompletableFuture<StorageResult<List<CurrencyRepository.PlayerDay>>> playerDaysSince(String day) {
        Objects.requireNonNull(day, "day");
        synchronized (stateLock) {
            if (closed) return closedFuture("currency service is closed");
            if (!ready || unavailable) {
                return CompletableFuture.completedFuture(StorageResult.failure(StorageFailure.NOT_READY,
                        unavailable ? "currency storage is unavailable" : "currency storage is loading"));
            }
        }
        try {
            return repository.playerDaysSince(day);
        } catch (RuntimeException failure) {
            return failedFuture(StorageFailure.FAILURE, failure.toString());
        }
    }

    /**
     * Publishes a wallet balance that another economy module committed to the shared database in its own transaction.
     *
     * <p>This is how the shop, quest, tax and guild modules keep the cache honest without handing their wallet leg to
     * {@link #apply}: they commit the balance themselves and report it here. The report carries the ledger row id, so a
     * publish that is delayed past a later commit is ignored instead of overwriting it, whichever thread the later
     * commit settles on.
     */
    public void publishCommitted(CommittedBalance committed) {
        Objects.requireNonNull(committed, "committed");
        synchronized (stateLock) {
            if (closed || unavailable) return;
            if (!ready) {
                // The load's snapshot may predate this commit; keep the newest per player and apply it after.
                CommittedBalance seen = duringLoad.get(committed.playerId());
                if (seen == null || seen.ledgerId() < committed.ledgerId()) duringLoad.put(committed.playerId(), committed);
                return;
            }
            publishLocked(committed);
        }
    }

    /** Applies one commit to the cache unless the cache already holds a newer one. Caller holds {@link #stateLock}. */
    private void publishLocked(CommittedBalance committed) {
        long newest = Math.max(snapshotWatermark, ledgerIds.getOrDefault(committed.playerId(), 0L));
        if (committed.ledgerId() <= newest) return;
        ledgerIds.put(committed.playerId(), committed.ledgerId());
        balances.put(committed.playerId(), committed.balanceAfter());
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
                        publishLocked(new CommittedBalance(mutation.playerId(), outcome.balanceAfter(),
                                outcome.ledgerId()));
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

    /** One atomic payment. Both wallets publish on the server thread only after the database committed both rows. */
    public CompletableFuture<StorageResult<CurrencyTransferResult>> transfer(
            UUID operationId, UUID fromPlayerId, UUID toPlayerId, long amount) {
        return transfer(new CurrencyTransfer(operationId, fromPlayerId, toPlayerId, amount, Instant.now()));
    }

    public CompletableFuture<StorageResult<CurrencyTransferResult>> transfer(CurrencyTransfer transfer) {
        Objects.requireNonNull(transfer, "transfer");
        CompletableFuture<StorageResult<CurrencyTransferResult>> future = new CompletableFuture<>();
        CompletableFuture<StorageResult<CurrencyTransferResult>> repositoryTransfer;
        synchronized (stateLock) {
            if (closed) return closedFuture("currency service is closed");
            if (!ready || unavailable) {
                return CompletableFuture.completedFuture(StorageResult.failure(StorageFailure.NOT_READY,
                        unavailable ? "currency storage is unavailable" : "currency storage is loading"));
            }
            accepted.add(future);
            try {
                repositoryTransfer = repository.transfer(transfer);
            } catch (RuntimeException failure) {
                accepted.remove(future);
                failRaw(future, StorageFailure.FAILURE, failure.toString());
                return future;
            }
        }
        try {
            repositoryTransfer.whenComplete((result, failure) -> {
                if (failure != null) {
                    fail(future, StorageFailure.FAILURE, failure.toString());
                } else if (!result.ok()) {
                    complete(future, result);
                } else if (result.valueOrNull().changed()) {
                    CurrencyTransferResult outcome = result.valueOrNull();
                    activate(future, () -> {
                        publishLocked(new CommittedBalance(transfer.fromPlayerId(), outcome.fromBalanceAfter(),
                                outcome.outLedgerId()));
                        publishLocked(new CommittedBalance(transfer.toPlayerId(), outcome.toBalanceAfter(),
                                outcome.inLedgerId()));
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

    public void close() {
        synchronized (stateLock) {
            if (closed) return;
            closed = true;
            ready = false;
            unavailable = true;
            balances.clear();
            ledgerIds.clear();
            snapshotWatermark = 0L;
            duringLoad.clear();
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
            ledgerIds.clear();
            snapshotWatermark = 0L;
            duringLoad.clear();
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
            ledgerIds.clear();
            snapshotWatermark = 0L;
            duringLoad.clear();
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
