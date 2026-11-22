package com.dave.nusacore.core.quest;

import java.util.Objects;
import java.util.UUID;

/**
 * One quest intent, before any rule has been applied.
 *
 * <p>A request carries only what the caller supplied. The rules, the eligibility, the split, and the payout are all
 * decided inside the write transaction against the state that is about to change, so a request can be retried against
 * fresh state without the caller having decided anything from a stale snapshot.
 */
public sealed interface QuestRequest {

    /** Define a new quest. Administrator only. */
    record Create(UUID actor, QuestDefinition definition) implements QuestRequest {
        public Create {
            Objects.requireNonNull(actor, "actor");
            Objects.requireNonNull(definition, "definition");
        }
    }

    /** Delete a quest and its progress. Administrator only. */
    record Delete(UUID actor, UUID questId) implements QuestRequest {
        public Delete {
            Objects.requireNonNull(actor, "actor");
            Objects.requireNonNull(questId, "questId");
        }
    }

    /**
     * An observed activity.
     *
     * <p>The player's guild is resolved inside the transaction from the guild tables, which live in the same database,
     * so a membership change cannot race the progress it would authorise.
     */
    record Signal(UUID playerId, QuestObjectiveKind kind, String subject, long amount) implements QuestRequest {
        public Signal {
            Objects.requireNonNull(playerId, "playerId");
            Objects.requireNonNull(kind, "kind");
            subject = subject == null ? "" : subject;
            if (amount < 1) {
                throw new IllegalArgumentException("signal amount must be at least 1");
            }
        }
    }

    /** Advance one player's progress on one quest by hand. Administrator only. */
    record Grant(UUID actor, UUID playerId, UUID questId, long amount) implements QuestRequest {
        public Grant {
            Objects.requireNonNull(actor, "actor");
            Objects.requireNonNull(playerId, "playerId");
            Objects.requireNonNull(questId, "questId");
            if (amount < 1) {
                throw new IllegalArgumentException("grant amount must be at least 1");
            }
        }
    }
}