package com.dave.nusacore.core.quest;

import java.util.Objects;
import java.util.UUID;

/**
 * The outcome of one quest request.
 *
 * <p>A refusal is a decision, not an exception. {@link #amount()} carries the figure the answer needs to be rendered:
 * the progress counted, the PP, GP or Scrip paid, or the target that was not reached.
 */
public record QuestResult(Status status, QuestDefinition quest, long amount, String detail) {

    public QuestResult {
        Objects.requireNonNull(status, "status");
    }

    /** A refusal with no quest and no figure. */
    public static QuestResult of(Status status) {
        return new QuestResult(status, null, 0L, null);
    }

    /** A refusal that names one piece of text, such as a quest title or a missing setting. */
    public static QuestResult of(Status status, String detail) {
        return new QuestResult(status, null, 0L, detail);
    }

    /** A refusal that names a figure. */
    public static QuestResult of(Status status, long amount) {
        return new QuestResult(status, null, amount, null);
    }

    /** A decision that names a quest. */
    public static QuestResult quest(Status status, QuestDefinition quest) {
        return new QuestResult(status, Objects.requireNonNull(quest, "quest"), 0L, null);
    }

    /** A decision that names a quest and a figure. */
    public static QuestResult quest(Status status, QuestDefinition quest, long amount) {
        return new QuestResult(status, Objects.requireNonNull(quest, "quest"), amount, null);
    }

    /** True when something durable changed. */
    public boolean changed() {
        return status.changed();
    }

    /** Every decision a quest request can reach. */
    public enum Status {
        // --- accepted, with a change ---
        DEFINED(true),
        /** An administrator changed a quest's own fields; progress is untouched. */
        UPDATED(true),
        DELETED(true),
        PROGRESSED(true),
        COMPLETED(true),
        /** A contract is on the board and the publisher's Scrip is in escrow. */
        PUBLISHED(true),
        /** A contract now belongs to the taker. */
        TAKEN(true),
        /** A contract went back to the board. */
        RELEASED(true),
        /** A contract was cancelled and its escrow refunded. */
        CANCELLED(true),
        /** The reward was already paid, so the signal changed nothing. */
        ALREADY_REWARDED(false),
        /** Progress was granted to a completed quest that is already rewarded. */
        ALREADY_COMPLETE(false),

        // --- refused, nothing changed ---
        NOT_READY(false),
        STORAGE_ERROR(false),
        /** No quest matches this signal. */
        NO_MATCH(false),
        /** The quest id is unknown. */
        UNKNOWN_QUEST(false),
        TITLE_INVALID(false),
        TARGET_INVALID(false),
        REWARD_INVALID(false),
        /** A guild quest must pay GP (GQ-009). */
        GUILD_QUEST_NEEDS_GP(false),
        /** The player has no guild, so a guild quest cannot count for them. */
        NO_GUILD(false),
        /** The signal came from a player who is not a member of the quest's guild. */
        NOT_A_MEMBER(false),
        /** The contributor is below the quest's eligibility threshold (GQ-033). */
        BELOW_THRESHOLD(false),
        /** An administrator grant of 0 or less. */
        AMOUNT_INVALID(false),
        /** The publisher cannot cover the escrow. */
        NOT_ENOUGH_SCRIP(false),
        /** Someone else already holds this contract. */
        CONTRACT_TAKEN(false),
        /** A contract that is already finished cannot be released or cancelled. */
        CONTRACT_DONE(false),
        /** Only the taker may release a contract. */
        NOT_TAKER(false),
        /** Only the publisher may cancel a contract. */
        NOT_PUBLISHER(false),
        /** A publisher cannot take the contract they are paying for. */
        OWN_CONTRACT(false);

        private final boolean changed;

        Status(boolean changed) {
            this.changed = changed;
        }

        /** True when this status means a durable change happened. */
        public boolean changed() {
            return changed;
        }
    }
}