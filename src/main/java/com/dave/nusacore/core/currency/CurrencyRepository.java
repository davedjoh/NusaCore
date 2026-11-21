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

    @Override
    void close();

    record CurrencySnapshot(Map<UUID, Long> balances, List<String> unreadableRows) {
        public CurrencySnapshot {
            balances = Map.copyOf(balances);
            unreadableRows = List.copyOf(unreadableRows);
        }

        public boolean complete() { return unreadableRows.isEmpty(); }
    }
}
