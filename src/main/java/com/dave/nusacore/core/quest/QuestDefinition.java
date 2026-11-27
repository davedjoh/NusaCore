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
        Instant createdAt) {

    /** Longest title accepted, short enough for one chat line. */
    public static final int MAX_TITLE = 48;

    /** Largest target accepted. */
    public static final long MAX_TARGET = 1_000_000L;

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

    /** This definition with a different active flag. */
    public QuestDefinition withActive(boolean nextActive) {
        return new QuestDefinition(id, scope, title, objective, target, reward, minContribution, nextActive, daily,
                createdAt);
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