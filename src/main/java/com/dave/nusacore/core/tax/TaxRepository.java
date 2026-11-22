package com.dave.nusacore.core.tax;

import com.dave.nusacore.core.storage.StorageResult;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Durable tax boundary. SQL implementations stay behind this interface. */
public interface TaxRepository extends AutoCloseable {

    /** Reads every invoice and every autodebit setting. */
    CompletableFuture<StorageResult<TaxSnapshot>> loadAll();

    /**
     * Decides and applies one request.
     *
     * <p>The decision, the pricing, the wallet debit, and the ledger row all happen in one transaction. {@code
     * candidates} is the current list of billable objects, supplied by the caller from the claim and guild caches; it
     * is used only by {@link TaxRequest.IssueDue} and is ignored by the other requests.
     */
    CompletableFuture<StorageResult<TaxApplyResult>> apply(TaxRequest request, List<TaxableObject> candidates,
            TaxPolicy policy);

    @Override
    void close();

    /**
     * One loaded world.
     *
     * @param state the invoices and autodebit settings
     * @param unreadableRows rows that could not be read; any entry makes the snapshot incomplete, which the service
     *     treats as unavailable rather than as an empty world
     */
    record TaxSnapshot(TaxState state, List<String> unreadableRows) {
        public TaxSnapshot {
            state = java.util.Objects.requireNonNull(state, "state");
            unreadableRows = List.copyOf(unreadableRows);
        }

        public boolean complete() {
            return unreadableRows.isEmpty();
        }
    }

    /**
     * The answer and the state after it.
     *
     * @param result what to report
     * @param state the committed view after the request; unchanged when the request was refused
     * @param issued how many invoices this request created, for the {@code /tax issue} answer
     */
    record TaxApplyResult(TaxResult result, TaxState state, int issued) {
        public TaxApplyResult {
            result = java.util.Objects.requireNonNull(result, "result");
            state = java.util.Objects.requireNonNull(state, "state");
        }
    }
}
