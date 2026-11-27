package com.dave.nusacore.core.tax;

import com.dave.nusacore.core.claim.ClaimKey;
import com.dave.nusacore.core.storage.StorageFailure;
import com.dave.nusacore.core.storage.StorageResult;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Tax rules over a durable repository, with a committed in-memory view.
 *
 * <p>The view is a single immutable {@link TaxState}. A write is applied by the repository and the resulting state
 * replaces the field, so a reader on the game thread either sees the state before a change or the state after it,
 * never a mixture. Reads never touch storage.
 *
 * <p>Readiness follows the same rule as guilds, quests, and claims: before the initial load finishes, and whenever
 * storage could not be opened or read, every read reports unknown and every write is refused.
 *
 * <p>Suspension is published after the financial commit. {@link #suspendedClaimKeys} is the source protection reads,
 * and it is derived from the committed invoice rows plus the current clock, so a server that was stopped for a month
 * comes back with the correct answer instead of a flag that aged wrongly.
 */
public final class TaxService {
    private final TaxRepository repository;
    private final Supplier<TaxPolicy> policy;
    private final Supplier<List<TaxableObject>> candidates;
    private final Consumer<Set<ClaimKey>> onSuspension;
    private final Clock clock;
    private final Set<CompletableFuture<?>> accepted = ConcurrentHashMap.newKeySet();
    private final Object stateLock = new Object();
    private volatile TaxState state = TaxState.empty();
    private volatile boolean ready;
    private volatile boolean unavailable;
    private boolean closed;

    public TaxService(TaxRepository repository, Supplier<TaxPolicy> policy,
            Supplier<List<TaxableObject>> candidates, Consumer<Set<ClaimKey>> onSuspension) {
        this(repository, policy, candidates, onSuspension, Clock.systemUTC());
    }

    public TaxService(TaxRepository repository, Supplier<TaxPolicy> policy,
            Supplier<List<TaxableObject>> candidates, Consumer<Set<ClaimKey>> onSuspension, Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.policy = Objects.requireNonNull(policy, "policy");
        this.candidates = Objects.requireNonNull(candidates, "candidates");
        this.onSuspension = Objects.requireNonNull(onSuspension, "onSuspension");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** Loads every invoice. Completes after the view is usable. */
    public CompletableFuture<StorageResult<TaxRepository.TaxSnapshot>> load() {
        CompletableFuture<StorageResult<TaxRepository.TaxSnapshot>> future = new CompletableFuture<>();
        CompletableFuture<StorageResult<TaxRepository.TaxSnapshot>> repositoryLoad;
        synchronized (stateLock) {
            if (closed) return failed("tax service is closed");
            if (unavailable) return failed("tax storage is unavailable");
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
                                "tax snapshot contains unreadable rows"));
                        return;
                    }
                    state = result.valueOrNull().state();
                    unavailable = false;
                    ready = true;
                    // Publish before completing, so a caller that joins the load observes the suspension it implies.
                    publishSuspension();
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

    /** True when the tax view is loaded and writable. */
    public boolean ready() {
        return ready && !unavailable && !closed;
    }

    /** True when storage failed for this session. */
    public boolean unavailable() {
        return unavailable;
    }

    /** The configured tariffs. */
    public TaxPolicy policy() {
        return policy.get();
    }

    /** Every invoice, from the cache only. */
    public List<TaxInvoice> invoices() {
        return ready() ? state.invoices() : List.of();
    }

    /** One invoice by id, from the cache only. */
    public Optional<TaxInvoice> invoice(UUID id) {
        Objects.requireNonNull(id, "id");
        return ready() ? state.invoice(id) : Optional.empty();
    }

    /** Every invoice owed by one payer, from the cache only. */
    public List<TaxInvoice> invoicesOf(UUID payer) {
        Objects.requireNonNull(payer, "payer");
        return ready() ? state.invoicesOf(payer) : List.of();
    }

    /** True when this payer enabled autodebit for this kind. */
    public boolean autodebit(UUID payer, TaxKind kind) {
        Objects.requireNonNull(payer, "payer");
        Objects.requireNonNull(kind, "kind");
        return ready() && state.autodebit(payer, kind);
    }

    /** What one payer still owes, from the cache only. */
    public long arrearsOf(UUID payer, Instant now) {
        Objects.requireNonNull(payer, "payer");
        Objects.requireNonNull(now, "now");
        return ready() ? state.arrearsOf(payer, now) : 0L;
    }

    /**
     * What one claim still owes at {@code now}, from the cache only.
     *
     * <p>Empty means the tax view cannot answer, so a caller can tell "nothing owed" from "not loaded". The claim
     * release guard needs that distinction: zero permits release, a positive amount refuses it, and an empty answer
     * leaves claim management independent of the economy being up.
     */
    public OptionalLong arrearsForClaim(ClaimKey key, Instant now) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(now, "now");
        if (!ready()) {
            return OptionalLong.empty();
        }
        String objectKey = TaxRules.objectKey(key.dimension(), key.chunkX(), key.chunkZ());
        long total = 0;
        for (TaxInvoice invoice : state.invoicesFor(TaxKind.ASSET, objectKey)) {
            if (TaxRules.status(invoice, now).arrears()) {
                total = Math.addExact(total, invoice.outstanding());
            }
        }
        return OptionalLong.of(total);
    }

    /** The claims suspended right now. Protection reads this. */
    public Set<ClaimKey> suspendedClaimKeys(Instant now) {
        Objects.requireNonNull(now, "now");
        return ready() ? state.suspendedClaimKeys(now) : Set.of();
    }

    /** The claims suspended at the current instant. */
    public Set<ClaimKey> suspendedClaimKeys() {
        return suspendedClaimKeys(now());
    }

    /**
     * Recomputes and republishes suspension.
     *
     * <p>Needed because a claim can become suspended with no request at all: the invoice was already issued, and only
     * the passage of time carried it past grace. Nothing else would notice, so the periodic tick calls this even when
     * nothing was issued and nothing was paid.
     */
    public void refreshSuspension() {
        publishSuspension();
    }

    /** The instant this service considers current. Commands use it so they share one clock with the repository. */
    public Instant now() {
        return clock.instant();
    }

    /** Decides and applies one request. The answer is produced only after the durable commit. */
    public CompletableFuture<TaxResult> apply(TaxRequest request) {
        Objects.requireNonNull(request, "request");
        synchronized (stateLock) {
            if (closed || !ready || unavailable) {
                return CompletableFuture.completedFuture(
                        TaxResult.of(TaxResult.Status.NOT_READY, unavailable ? "unavailable" : "loading"));
            }
        }
        CompletableFuture<TaxResult> future = new CompletableFuture<>();
        CompletableFuture<StorageResult<TaxRepository.TaxApplyResult>> repositoryApply;
        try {
            repositoryApply = repository.apply(request, candidates.get(), policy.get());
        } catch (RuntimeException failure) {
            return CompletableFuture.completedFuture(TaxResult.of(TaxResult.Status.STORAGE_ERROR));
        }
        try {
            repositoryApply.whenComplete((result, failure) -> {
                if (failure != null || result == null || result.failed()) {
                    future.complete(TaxResult.of(TaxResult.Status.STORAGE_ERROR));
                    return;
                }
                TaxRepository.TaxApplyResult applied = result.valueOrNull();
                synchronized (stateLock) {
                    if (!closed) {
                        state = applied.state();
                    }
                }
                if (applied.issued() > 0 || request instanceof TaxRequest.Pay
                        || request instanceof TaxRequest.RunAutodebit) {
                    publishSuspension();
                }
                future.complete(applied.result());
            });
        } catch (RuntimeException failure) {
            future.complete(TaxResult.of(TaxResult.Status.STORAGE_ERROR));
        }
        return future;
    }

    /** Marks storage unusable for this session. */
    public void markUnavailable() {
        synchronized (stateLock) {
            if (closed) return;
            unavailable = true;
            ready = false;
            state = TaxState.empty();
        }
        publishSuspension();
    }

    /** Closes the repository and makes every later answer unavailable. */
    public void close() {
        synchronized (stateLock) {
            if (closed) return;
            closed = true;
            ready = false;
            unavailable = true;
            state = TaxState.empty();
            for (CompletableFuture<?> future : accepted) {
                completeClosed(future);
            }
            accepted.clear();
        }
        publishSuspension();
        repository.close();
    }

    /** Pushes the current suspension set to whoever cares, which is claim protection. */
    private void publishSuspension() {
        try {
            onSuspension.accept(suspendedClaimKeys());
        } catch (RuntimeException failure) {
            // A failed projection must not take the tax view down; protection fails closed on its own readiness.
        }
    }

    private static void completeClosed(CompletableFuture<?> future) {
        @SuppressWarnings("unchecked")
        CompletableFuture<Object> target = (CompletableFuture<Object>) future;
        target.complete(StorageResult.failure(StorageFailure.CLOSED, "tax service closed"));
    }

    private static <T> CompletableFuture<StorageResult<T>> failed(String detail) {
        return CompletableFuture.completedFuture(StorageResult.failure(StorageFailure.CLOSED, detail));
    }
}
