package com.dave.nusacore.core.transport;

import com.dave.nusacore.core.storage.StorageResult;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Durable transport boundary. SQL implementations stay behind this interface. */
public interface TransportRepository extends AutoCloseable {

    /** Reads every registration. */
    CompletableFuture<StorageResult<TransportSnapshot>> loadAll();

    /**
     * Decides and applies one request.
     *
     * <p>The decision, the wallet debit, the ledger row, and the registration row all happen in one transaction, so a
     * licence can never be charged without being recorded, and never recorded without being charged.
     */
    CompletableFuture<StorageResult<TransportApplyResult>> apply(TransportRequest request, TransportPolicy policy);

    @Override
    void close();

    /**
     * One loaded world.
     *
     * @param state every registration
     * @param unreadableRows rows that could not be read; any entry makes the snapshot incomplete, which the service
     *     treats as unavailable rather than as an empty world
     */
    record TransportSnapshot(TransportState state, List<String> unreadableRows) {
        public TransportSnapshot {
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
     */
    record TransportApplyResult(TransportResult result, TransportState state) {
        public TransportApplyResult {
            result = java.util.Objects.requireNonNull(result, "result");
            state = java.util.Objects.requireNonNull(state, "state");
        }
    }
}
