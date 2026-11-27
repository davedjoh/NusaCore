package com.dave.nusacore.core.shop;

import com.dave.nusacore.core.storage.StorageResult;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Durable boundary for the shop. The SQL implementation stays behind this interface. */
public interface ShopRepository extends AutoCloseable {

    /** Reads every stored price penalty. */
    CompletableFuture<StorageResult<ShopSnapshot>> loadAll();

    /**
     * Records one sale.
     *
     * <p>The wallet credit, the ledger row, and the seller's new price penalty commit in one transaction, so a crash
     * cannot pay a seller without charging them the lower price the next sale expects. A repeated operation id is
     * answered from the ledger rather than paid twice.
     */
    CompletableFuture<StorageResult<SaleOutcome>> applySale(SaleRecord sale);

    @Override
    void close();

    /** One seller's price state for one item. */
    record PriceKey(UUID playerId, String itemId) {
        public PriceKey {
            Objects.requireNonNull(playerId, "playerId");
            Objects.requireNonNull(itemId, "itemId");
        }
    }

    /**
     * The stored penalty.
     *
     * @param penaltyPercent percentage points off the normal price
     * @param raisedAt when the penalty last rose; recovery is measured from here
     */
    record PriceState(int penaltyPercent, Instant raisedAt) {
        public PriceState {
            Objects.requireNonNull(raisedAt, "raisedAt");
            if (penaltyPercent < 0) throw new IllegalArgumentException("penalty cannot be negative");
        }
    }

    /**
     * One loaded world.
     *
     * @param prices every stored penalty
     * @param unreadableRows rows that could not be read; any entry makes the snapshot incomplete, which the service
     *     treats as unavailable rather than as an empty shop
     */
    record ShopSnapshot(Map<PriceKey, PriceState> prices, List<String> unreadableRows) {
        public ShopSnapshot {
            prices = Map.copyOf(prices);
            unreadableRows = List.copyOf(unreadableRows);
        }

        public boolean complete() {
            return unreadableRows.isEmpty();
        }
    }

    /**
     * One sale to write.
     *
     * @param operationId idempotency key for the ledger row
     * @param playerId the seller
     * @param itemId the registry id sold
     * @param count units removed from the seller's inventory
     * @param amount Scrip to credit
     * @param penaltyBefore the penalty the quote was priced at
     * @param penaltyAfter the penalty this sale leaves behind
     */
    record SaleRecord(UUID operationId, UUID playerId, String itemId, int count, long amount,
            int penaltyBefore, int penaltyAfter, Instant occurredAt) {
        public SaleRecord {
            Objects.requireNonNull(operationId, "operationId");
            Objects.requireNonNull(playerId, "playerId");
            Objects.requireNonNull(itemId, "itemId");
            Objects.requireNonNull(occurredAt, "occurredAt");
            if (count < 1) throw new IllegalArgumentException("a sale needs at least one unit");
            if (amount < 0) throw new IllegalArgumentException("a sale cannot pay a negative amount");
            if (penaltyBefore < 0 || penaltyAfter < penaltyBefore) {
                throw new IllegalArgumentException("a sale cannot lower the penalty");
            }
        }

        /** What the ledger records, so a player can see what the sale was for. */
        public String reference() {
            return itemId + " x" + count;
        }
    }

    /**
     * The outcome of a sale.
     *
     * @param applied true when this call wrote the sale, false when the operation id was already paid
     * @param balanceAfter the seller's wallet after the sale
     */
    record SaleOutcome(boolean applied, long balanceAfter) {
    }
}
