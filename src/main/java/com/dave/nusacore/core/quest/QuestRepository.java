package com.dave.nusacore.core.quest;

import com.dave.nusacore.core.storage.StorageResult;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Durable quest boundary. SQL implementations stay behind this interface. */
public interface QuestRepository extends AutoCloseable {

    /** Reads every definition, progress row, point balance, contribution, and undelivered item. */
    CompletableFuture<StorageResult<QuestSnapshot>> loadAll();

    /**
     * Decides and applies one request.
     *
     * <p>The decision, the eligibility, the split, the Scrip ledger row, the GP, the progress mark, and the pending
     * items all happen in one transaction.
     */
    CompletableFuture<StorageResult<QuestApplyResult>> apply(QuestRequest request);

    /** Undelivered item rewards for one player, oldest first. */
    CompletableFuture<StorageResult<List<PendingItem>>> pendingItems(UUID player);

    /** Marks item rewards as delivered. */
    CompletableFuture<StorageResult<Integer>> markDelivered(List<Long> ids, Instant at);

    @Override
    void close();

    /**
     * One loaded world.
     *
     * @param state the definitions, progress, points, and contributions
     * @param unreadableRows rows that could not be read; any entry makes the snapshot incomplete, which the service
     *     treats as unavailable rather than as an empty world
     */
    record QuestSnapshot(QuestState state, List<String> unreadableRows) {
        public QuestSnapshot {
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
     * @param state the committed view after the request
     * @param rewardRecipients players who received a pending item and should be offered delivery now
     */
    record QuestApplyResult(QuestResult result, QuestState state, List<UUID> rewardRecipients) {
        public QuestApplyResult {
            result = java.util.Objects.requireNonNull(result, "result");
            state = java.util.Objects.requireNonNull(state, "state");
            rewardRecipients = List.copyOf(rewardRecipients);
        }
    }

    /** One undelivered item reward. */
    record PendingItem(long id, UUID player, String itemId, int count) {
        public PendingItem {
            player = java.util.Objects.requireNonNull(player, "player");
            itemId = java.util.Objects.requireNonNull(itemId, "itemId");
        }
    }
}