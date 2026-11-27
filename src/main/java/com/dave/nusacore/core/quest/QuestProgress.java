package com.dave.nusacore.core.quest;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One owner's progress on one quest.
 *
 * <p>{@code rewardedAt} is the idempotency mark. A completed quest is rewarded exactly once; a second signal that
 * arrives after completion finds a non-null mark and changes nothing, which is what stops a duplicate kill or a
 * retried command from paying twice (GQ-010).
 *
 * @param questId the quest
 * @param ownerId the player for a personal quest, the guild for a guild quest
 * @param cycle the progress cycle: 1 for a normal quest, the UTC day number for a daily one
 * @param progress how much has been counted, capped at the target once complete
 * @param completedAt when progress reached the target, or {@code null}
 * @param rewardedAt when the reward was paid, or {@code null}
 */
public record QuestProgress(
        UUID questId,
        UUID ownerId,
        int cycle,
        long progress,
        Instant completedAt,
        Instant rewardedAt) {

    public QuestProgress {
        Objects.requireNonNull(questId, "questId");
        Objects.requireNonNull(ownerId, "ownerId");
        if (cycle < 1) {
            throw new IllegalArgumentException("cycle must be at least 1");
        }
        if (progress < 0) {
            throw new IllegalArgumentException("progress cannot be negative");
        }
    }

    /** A quest nobody has started. */
    public static QuestProgress empty(UUID questId, UUID ownerId) {
        return empty(questId, ownerId, 1);
    }

    /** A quest nobody has started in one cycle. */
    public static QuestProgress empty(UUID questId, UUID ownerId, int cycle) {
        return new QuestProgress(questId, ownerId, cycle, 0, null, null);
    }

    /** True when the target was reached. */
    public boolean complete() {
        return completedAt != null;
    }

    /** True when the reward has been paid. */
    public boolean rewarded() {
        return rewardedAt != null;
    }

    /** This progress with more counted, without changing completion. */
    public QuestProgress withProgress(long next, long target) {
        long capped = Math.min(Math.max(next, 0), target);
        return new QuestProgress(questId, ownerId, cycle, capped, completedAt, rewardedAt);
    }

    /** This progress marked complete at {@code at}. */
    public QuestProgress completed(Instant at) {
        return new QuestProgress(questId, ownerId, cycle, progress, at, rewardedAt);
    }

    /** This progress marked rewarded at {@code at}. */
    public QuestProgress rewarded(Instant at) {
        return new QuestProgress(questId, ownerId, cycle, progress, completedAt, at);
    }
}