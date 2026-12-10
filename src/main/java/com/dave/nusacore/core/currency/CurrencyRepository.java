package com.dave.nusacore.core.currency;

import com.dave.nusacore.core.storage.StorageResult;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Durable currency boundary. SQL implementations stay behind this interface. */
public interface CurrencyRepository extends AutoCloseable {
    CompletableFuture<StorageResult<CurrencySnapshot>> loadAll();

    CompletableFuture<StorageResult<CurrencyMutationResult>> apply(CurrencyMutation mutation);

    /**
     * Moves Scrip between two wallets in one transaction.
     *
     * <p>There is no two-step version of this on purpose: the debit and the credit commit together or not at all.
     */
    CompletableFuture<StorageResult<CurrencyTransferResult>> transfer(CurrencyTransfer transfer);

    /**
     * Totals per ledger reason since an instant, for read-only economy monitoring.
     *
     * <p>This never writes and never changes a balance. Transfers appear as their own reason pair, so a caller that
     * wants creation and destruction can leave {@code TRANSFER_IN} and {@code TRANSFER_OUT} out and treat the rest as
     * faucet and sink.
     */
    CompletableFuture<StorageResult<List<ReasonTotal>>> reasonTotals(Instant since);

    @Override
    void close();

    /** One reason's net Scrip movement over the queried window. */
    record ReasonTotal(String reason, long total) {
        public ReasonTotal {
            if (reason == null || reason.isBlank()) throw new IllegalArgumentException("blank reason");
        }
    }

    record CurrencySnapshot(Map<UUID, Long> balances, List<String> unreadableRows, long lastLedgerId) {
        public CurrencySnapshot {
            balances = Map.copyOf(balances);
            unreadableRows = List.copyOf(unreadableRows);
            if (lastLedgerId < 0) throw new IllegalArgumentException("negative ledger id");
        }

        /** A snapshot from a store that keeps no ledger, so no commit can be known to be already included. */
        public CurrencySnapshot(Map<UUID, Long> balances, List<String> unreadableRows) {
            this(balances, unreadableRows, 0L);
        }

        public boolean complete() { return unreadableRows.isEmpty(); }
    }
}
