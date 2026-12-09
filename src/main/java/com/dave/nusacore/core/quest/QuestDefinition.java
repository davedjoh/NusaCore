package com.dave.nusacore.core.quest;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One administrator-created quest (GQ-005).
 *
 * <p>Definitions are data, not code: an administrator creates them by command and they are stored, so adding a quest
 * never needs a rebuild. Nothing in this version lets a player create one; player-made contracts wait on the GQ-005
 * vote.
 *
 * <p>{@code minContribution} is the guild-quest eligibility threshold of GQ-033. A contributor below it receives no
 * Scrip share and no item, which is what stops a player who joined one kill before completion from taking a cut. It is
 * 0 for a personal quest, which has one owner and nothing to be eligible against.
 *
 * <p>{@code cycle} is fixed at 1 because no reset policy is decided. It is stored anyway, so a future reset is a
 * migration rather than a redesign of the key.
 *
 * @param id the quest's identity
 * @param scope who owns the progress
 * @param title a short name shown to players
 * @param objective what the quest counts
 * @param target how much progress completes it
 * @param reward what finishing pays
 * @param minContribution the guild-quest eligibility threshold, 0 for none
 * @param active whether the quest is offered and whether signals advance it
 * @param createdAt when the definition was created
 */
public record QuestDefinition(
        UUID id,
        QuestScope scope,
        String title,
        QuestObjective objective,
        long target,
        QuestReward reward,
        long minContribution,
        boolean active,
        boolean daily,
        Instant createdAt,
        UUID publisherId,
        long escrow,
        UUID takenBy) {

    /** Longest title accepted, short enough for one chat line. */
    public static final int MAX_TITLE = 48;

    /** Largest target accepted. */
    public static final long MAX_TARGET = 1_000_000L;

    /** Every definition written before contracts existed has no publisher, no escrow, and no taker. */
    public QuestDefinition(UUID id, QuestScope scope, String title, QuestObjective objective, long target,
            QuestReward reward, long minContribution, boolean active, boolean daily, Instant createdAt) {
        this(id, scope, title, objective, target, reward, minContribution, active, daily, createdAt, null, 0L, null);
    }

    public QuestDefinition {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(objective, "objective");
        Objects.requireNonNull(reward, "reward");
        Objects.requireNonNull(createdAt, "createdAt");
        String trimmed = title == null ? "" : title.trim();
        if (trimmed.length() < 3 || trimmed.length() > MAX_TITLE) {
            throw new IllegalArgumentException("quest title must be 3 to " + MAX_TITLE + " characters");
        }
        for (int index = 0; index < trimmed.length(); index++) {
            if (Character.isISOControl(trimmed.charAt(index))) {
                throw new IllegalArgumentException("quest title must be one line");
            }
        }
        title = trimmed;
        if (target < 1 || target > MAX_TARGET) {
            throw new IllegalArgumentException("quest target must be between 1 and " + MAX_TARGET);
        }
        if (minContribution < 0 || minContribution > MAX_TARGET) {
            throw new IllegalArgumentException("minContribution must be between 0 and " + MAX_TARGET);
        }
        if (scope == QuestScope.GUILD && reward.points() == 0) {
            // GQ-009: a guild quest must pay GP. A guild quest with no GP is a personal quest in disguise.
            throw new IllegalArgumentException("a guild quest must reward GP");
        }
        if (escrow < 0 || escrow > MAX_TARGET) {
            throw new IllegalArgumentException("escrow must be between 0 and " + MAX_TARGET);
        }
        if (publisherId == null) {
            if (escrow != 0 || takenBy != null) {
                throw new IllegalArgumentException("only a contract carries an escrow or a taker");
            }
        } else {
            // A contract is one player paying another, not a quest a guild shares and not a daily quest: the escrow
            // is paid once, to the one taker, and the server never adds to it.
            if (scope != QuestScope.PERSONAL) throw new IllegalArgumentException("a contract is a personal quest");
            if (publisherId.equals(takenBy)) throw new IllegalArgumentException("a publisher cannot take their own contract");
            if (escrow < 1) throw new IllegalArgumentException("a contract needs an escrow");
            if (reward.points() != 0 || !reward.items().isEmpty() || daily) {
                throw new IllegalArgumentException("a contract pays Scrip only, once");
            }
            if (reward.scrip() != escrow) {
                throw new IllegalArgumentException("a contract's reward and escrow must agree");
            }
        }
    }

    /** True when this quest was written by a player rather than an administrator. */
    public boolean contract() {
        return publisherId != null;
    }

    /** True while a contract is on the board. */
    public boolean open() {
        return contract() && takenBy == null;
    }

    /** True while one player holds a contract they have not finished. */
    public boolean taken() {
        return contract() && takenBy != null;
    }

    /** This contract with a different taker, or none. A non-contract is returned unchanged. */
    public QuestDefinition withTakenBy(UUID taker) {
        if (!contract()) return this;
        return new QuestDefinition(id, scope, title, objective, target, reward, minContribution, active, daily,
                createdAt, publisherId, escrow, taker);
    }

    /** A new active personal quest. */
    public static QuestDefinition personal(UUID id, String title, QuestObjective objective, long target,
            QuestReward reward, Instant createdAt) {
        return new QuestDefinition(id, QuestScope.PERSONAL, title, objective, target, reward, 0, true, false,
                createdAt);
    }

    /** A new active guild quest. */
    public static QuestDefinition guild(UUID id, String title, QuestObjective objective, long target,
            QuestReward reward, long minContribution, Instant createdAt) {
        return new QuestDefinition(id, QuestScope.GUILD, title, objective, target, reward, minContribution, true,
                false, createdAt);
    }

    /** This definition with a different title. */
    public QuestDefinition withTitle(String nextTitle) {
        return new QuestDefinition(id, scope, nextTitle, objective, target, reward, minContribution, active, daily,
                createdAt, publisherId, escrow, takenBy);
    }

    /** This definition with a different target. */
    public QuestDefinition withTarget(long nextTarget) {
        return new QuestDefinition(id, scope, title, objective, nextTarget, reward, minContribution, active, daily,
                createdAt, publisherId, escrow, takenBy);
    }

    /** This definition with a different reward. A contract's escrow cannot be edited, because its money is already held. */
    public QuestDefinition withReward(QuestReward nextReward) {
        if (contract()) throw new IllegalStateException("a contract's reward is its held escrow");
        return new QuestDefinition(id, scope, title, objective, target, nextReward, minContribution, active, daily,
                createdAt, publisherId, escrow, takenBy);
    }

    /** This definition with a different minimum contribution. */
    public QuestDefinition withMinContribution(long nextMinimum) {
        return new QuestDefinition(id, scope, title, objective, target, reward, nextMinimum, active, daily,
                createdAt, publisherId, escrow, takenBy);
    }

    /** This definition with a different daily flag. */
    public QuestDefinition withDaily(boolean nextDaily) {
        return new QuestDefinition(id, scope, title, objective, target, reward, minContribution, active, nextDaily,
                createdAt, publisherId, escrow, takenBy);
    }

    /** This definition with a different active flag. */
    public QuestDefinition withActive(boolean nextActive) {
        return new QuestDefinition(id, scope, title, objective, target, reward, minContribution, nextActive, daily,
                createdAt, publisherId, escrow, takenBy);
    }

    /**
     * A contract one player publishes, paying {@code escrow} Scrip to whoever finishes it first.
     *
     * <p>The reward and the escrow are the same figure on purpose: the payout on completion is the money the publisher
     * already paid in, so no Scrip is created by a contract.
     */
    public static QuestDefinition contract(UUID id, UUID publisherId, String title, QuestObjective objective,
            long target, long escrow, Instant createdAt) {
        return new QuestDefinition(id, QuestScope.PERSONAL, title, objective, target,
                new QuestReward(0L, escrow, java.util.List.of(), false), 0, true, false, createdAt, publisherId,
                escrow, null);
    }

    /**
     * The progress cycle this quest counts in.
     *
     * <p>A daily quest uses the UTC day number, so its progress row is a different row tomorrow and yesterday's count
     * cannot leak into today. Every other quest keeps cycle 1, which is the row it has always used.
     */
    public int cycleAt(Instant now) {
        Objects.requireNonNull(now, "now");
        return daily ? (int) Math.floorDiv(now.getEpochSecond(), 86_400L) : 1;
    }

    /** True when the quest counts guild progress. */
    public boolean guildScope() {
        return scope == QuestScope.GUILD;
    }
}