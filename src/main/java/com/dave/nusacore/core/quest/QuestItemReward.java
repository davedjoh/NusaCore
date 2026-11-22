package com.dave.nusacore.core.quest;

import java.util.Objects;

/**
 * One item entry in a quest's reward list.
 *
 * <p>The id is a namespaced item id rather than an {@code Item} instance, so a definition can be stored, read and
 * validated without a running game. The server resolves the id to an item when it delivers.
 *
 * <p>The dynamic item budget of GQ-031 is not implemented: {@code base_budget}, {@code contributor_bonus} and
 * {@code max_budget} are open in the decision log, so an administrator states the list directly instead of a formula
 * inventing a number.
 *
 * @param itemId the namespaced item id
 * @param count how many one award gives, or the total to split when the quest shares items
 */
public record QuestItemReward(String itemId, int count) {
    /** The largest count one entry may hold, so a definition cannot promise a full inventory per award. */
    public static final int MAX_COUNT = 640;

    public QuestItemReward {
        Objects.requireNonNull(itemId, "itemId");
        String trimmed = itemId.trim();
        if (trimmed.length() < 3 || trimmed.length() > 128 || !trimmed.contains(":")) {
            throw new IllegalArgumentException("item id must be a namespaced id, got: " + itemId);
        }
        itemId = trimmed;
        if (count < 1 || count > MAX_COUNT) {
            throw new IllegalArgumentException("item count must be between 1 and " + MAX_COUNT + ", got " + count);
        }
    }
}