package com.dave.nusacore.core.currency;

import com.dave.nusacore.core.storage.StorageResult;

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

    @Override
    void close();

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
