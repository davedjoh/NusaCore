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

    /**
     * Publish a contract: the publisher's Scrip becomes the reward, held by the server until someone finishes.
     *
     * <p>The price is charged inside the same transaction that writes the row, so a publish either costs money and
     * exists or costs nothing and does not exist.
     */
    record Publish(UUID publisherId, String title, QuestObjectiveKind kind, String subject, long target, long escrow)
            implements QuestRequest {
        public Publish {
            Objects.requireNonNull(publisherId, "publisherId");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(title, "title");
            subject = subject == null ? "" : subject;
            if (kind == QuestObjectiveKind.ADMIN) {
                // Only an administrator may hand out progress, so a paid contract cannot be one an admin completes.
                throw new IllegalArgumentException("a contract cannot be admin-counted");
            }
            if (target < 1 || target > QuestDefinition.MAX_TARGET) {
                throw new IllegalArgumentException("contract target must be between 1 and "
                        + QuestDefinition.MAX_TARGET);
            }
            if (escrow < 1 || escrow > QuestReward.MAX_AMOUNT) {
                throw new IllegalArgumentException("contract reward must be between 1 and " + QuestReward.MAX_AMOUNT);
            }
        }
    }

    /**
     * Replace an administrator quest with an edited copy of itself.
     *
     * <p>Only the definition's own fields may change. Its id and creation instant stay, so progress survives an edit;
     * a contract is refused because its escrow is already held.
     */
    record Update(QuestDefinition definition) implements QuestRequest {
        public Update {
            Objects.requireNonNull(definition, "definition");
            if (definition.contract()) {
                throw new IllegalArgumentException("a contract cannot be edited by an administrator");
            }
        }
    }

    /** Take an open contract. First one wins; a second take is refused. */
    record Take(UUID takerId, String title) implements QuestRequest {
        public Take {
            Objects.requireNonNull(takerId, "takerId");
            Objects.requireNonNull(title, "title");
        }
    }

    /** Put a taken contract back on the board. Only the taker may do this, and only before it is finished. */
    record Release(UUID takerId, String title) implements QuestRequest {
        public Release {
            Objects.requireNonNull(takerId, "takerId");
            Objects.requireNonNull(title, "title");
        }
    }

    /** Cancel a contract and refund the publisher. A finished contract cannot be cancelled. */
    record Cancel(UUID publisherId, String title) implements QuestRequest {
        public Cancel {
            Objects.requireNonNull(publisherId, "publisherId");
            Objects.requireNonNull(title, "title");
        }
    }
}