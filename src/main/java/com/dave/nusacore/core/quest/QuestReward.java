package com.dave.nusacore.core.quest;

import java.util.List;
import java.util.Objects;

/**
 * What finishing a quest pays.
 *
 * <p>The fields are split by scope because the decision log splits them:
 * <ul>
 *   <li>A personal quest may give PP, Scrip, items, or any combination (GQ-008).</li>
 *   <li>A guild quest must give GP and may add Scrip and/or items as a bonus (GQ-009). The Scrip figure is one total
 *       for the completion, split among eligible contributors (GQ-030); the item list follows
 *       {@link #shareItems()}.</li>
 * </ul>
 *
 * @param points PP for a personal quest, GP for a guild quest
 * @param scrip Scrip for a personal quest, or the total Scrip bonus to split for a guild quest
 * @param items the item entries
 * @param shareItems for a guild quest, whether {@code items} is a pool split proportionally (GQ-032) rather than one
 *     award per eligible contributor. Ignored for a personal quest, which is never shared.
 */
public record QuestReward(long points, long scrip, List<QuestItemReward> items, boolean shareItems) {
    /** The largest Scrip or point figure one quest may pay, so a typo cannot drain a wallet. */
    public static final long MAX_AMOUNT = 1_000_000_000L;

    public QuestReward {
        Objects.requireNonNull(items, "items");
        items = List.copyOf(items);
        if (points < 0 || points > MAX_AMOUNT) {
            throw new IllegalArgumentException("points must be between 0 and " + MAX_AMOUNT);
        }
        if (scrip < 0 || scrip > MAX_AMOUNT) {
            throw new IllegalArgumentException("scrip must be between 0 and " + MAX_AMOUNT);
        }
    }

    /** A reward with nothing configured, used when a definition omits a field. */
    public static QuestReward none() {
        return new QuestReward(0, 0, List.of(), false);
    }

    /** True when nothing at all is paid. */
    public boolean isEmpty() {
        return points == 0 && scrip == 0 && items.isEmpty();
    }

    /** A personal reward. */
    public static QuestReward personal(long pp, long scrip, List<QuestItemReward> items) {
        return new QuestReward(pp, scrip, items, false);
    }

    /** A guild reward. GP is the required part (GQ-009). */
    public static QuestReward guild(long gp, long scripBonus, List<QuestItemReward> items, boolean shareItems) {
        return new QuestReward(gp, scripBonus, items, shareItems);
    }
}