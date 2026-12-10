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

    /**
     * Writes one player's daily snapshot, replacing an earlier row for the same day and player.
     *
     * <p>Replacement is deliberate: the last snapshot of a day is the balance they ended the day with, and a player
     * who reconnects twice must not leave two rows that a report would have to guess between.
     */
    CompletableFuture<StorageResult<Integer>> recordPlayerDay(PlayerDay row);

    /** Every snapshot at or after a {@code yyyy-MM-dd} date, ordered by day and player. */
    CompletableFuture<StorageResult<List<PlayerDay>>> playerDaysSince(String day);

    @Override
    void close();

    /** One player's end-of-day picture: wallet and lifetime play ticks. */
    record PlayerDay(String day, UUID playerId, long balance, long playTicks) {
        public PlayerDay {
            if (day == null || day.length() != 10) throw new IllegalArgumentException("day must be yyyy-MM-dd");
            if (playerId == null) throw new IllegalArgumentException("player id is required");
            if (balance < 0 || playTicks < 0) throw new IllegalArgumentException("negative snapshot value");
        }
    }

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
