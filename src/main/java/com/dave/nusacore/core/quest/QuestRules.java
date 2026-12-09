package com.dave.nusacore.core.quest;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * The quest rules as pure functions.
 *
 * <p>Nothing here reads a database or a game object. The repository calls these from inside its transaction, so the
 * same function that a unit test exercises is the one that decides a live payout.
 */
public final class QuestRules {

    private QuestRules() {
    }

    /** Progress after counting {@code amount} more, and whether this call reached the target. */
    public record Advance(QuestProgress progress, boolean completedNow) {
        public Advance {
            Objects.requireNonNull(progress, "progress");
        }
    }

    /**
     * Counts progress and marks completion.
     *
     * <p>A quest that is already complete never completes twice, and its progress stops at the target, so a late
     * signal cannot inflate a stored number or pay a second time.
     */
    public static Advance advance(QuestProgress current, long target, long amount, Instant now) {
        Objects.requireNonNull(current, "current");
        Objects.requireNonNull(now, "now");
        if (target < 1) {
            throw new IllegalArgumentException("target must be at least 1");
        }
        if (amount < 0) {
            throw new IllegalArgumentException("amount cannot be negative");
        }
        if (current.complete()) {
            return new Advance(current, false);
        }
        long next = current.progress() + amount;
        if (next >= target) {
            return new Advance(current.withProgress(target, target).completed(now), true);
        }
        return new Advance(current.withProgress(next, target), false);
    }

    /**
     * The contributors who may receive a guild-quest bonus (GQ-033).
     *
     * <p>A contributor at or above the threshold is eligible. When the threshold is 0 every contributor is eligible.
     */
    public static Map<UUID, Long> eligible(Map<UUID, Long> contributions, long minContribution) {
        Objects.requireNonNull(contributions, "contributions");
        long threshold = Math.max(0, minContribution);
        Map<UUID, Long> eligible = new LinkedHashMap<>();
        contributions.forEach((player, amount) -> {
            if (amount != null && amount >= threshold && amount > 0) {
                eligible.put(player, amount);
            }
        });
        return eligible;
    }

    /**
     * The Scrip each eligible contributor receives from one guild-quest completion (GQ-030).
     *
     * <p>One fixed total is divided by contribution, so adding contributors does not increase the total.
     */
    public static Map<UUID, Long> scripShares(QuestDefinition definition, Map<UUID, Long> contributions) {
        Objects.requireNonNull(definition, "definition");
        long total = definition.reward().scrip();
        if (total <= 0) {
            return Map.of();
        }
        Map<UUID, Long> eligible = eligible(contributions, definition.minContribution());
        if (eligible.isEmpty()) {
            return Map.of();
        }
        return ProportionalSplit.split(total, eligible);
    }

    /**
     * The item each eligible contributor receives from one guild-quest completion.
     *
     * <p>When the quest shares its items, each entry's {@code count} is one pool divided by contribution with the same
     * deterministic rounding as the Scrip split (GQ-032). When it does not share, every eligible contributor receives
     * the full entry, which is the shape a non-stackable or rare item needs: one item cannot be divided.
     *
     * @return recipient to item id to count; an item whose share rounds to 0 is omitted rather than recorded as a
     *     zero-count award
     */
    public static Map<UUID, Map<String, Long>> itemAllocations(QuestDefinition definition,
            Map<UUID, Long> contributions) {
        Objects.requireNonNull(definition, "definition");
        List<QuestItemReward> items = definition.reward().items();
        if (items.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Long> eligible = eligible(contributions, definition.minContribution());
        if (eligible.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Map<String, Long>> allocations = new LinkedHashMap<>();
        if (definition.reward().shareItems()) {
            for (QuestItemReward item : items) {
                Map<UUID, Long> shares = ProportionalSplit.split(item.count(), eligible);
                shares.forEach((player, count) -> {
                    if (count > 0) {
                        allocations.computeIfAbsent(player, ignored -> new LinkedHashMap<>())
                                .merge(item.itemId(), count, Long::sum);
                    }
                });
            }
        } else {
            for (UUID player : eligible.keySet()) {
                Map<String, Long> perPlayer = new LinkedHashMap<>();
                for (QuestItemReward item : items) {
                    perPlayer.merge(item.itemId(), (long) item.count(), Long::sum);
                }
                allocations.put(player, perPlayer);
            }
        }
        return allocations;
    }

    /**
     * A deterministic ledger operation id for one reward.
     *
     * <p>Derived from the quest, the recipient and the cycle, so a retried completion produces the same id and the
     * ledger's unique constraint refuses a second payment instead of paying twice.
     */
    public static UUID rewardOperationId(UUID questId, UUID recipient, int cycle) {
        Objects.requireNonNull(questId, "questId");
        Objects.requireNonNull(recipient, "recipient");
        String seed = "nusacore-quest:" + questId + ":" + recipient + ":" + cycle;
        return UUID.nameUUIDFromBytes(seed.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /** The ledger operation id for the escrow a publisher pays when a contract is written. */
    public static UUID escrowOperationId(UUID contractId, UUID publisher) {
        Objects.requireNonNull(contractId, "contractId");
        Objects.requireNonNull(publisher, "publisher");
        String seed = "nusacore-contract-escrow:" + contractId + ":" + publisher;
        return UUID.nameUUIDFromBytes(seed.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /** The ledger operation id for returning a cancelled contract's escrow. */
    public static UUID refundOperationId(UUID contractId) {
        Objects.requireNonNull(contractId, "contractId");
        String seed = "nusacore-contract-refund:" + contractId;
        return UUID.nameUUIDFromBytes(seed.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /**
     * Validates a draft before it is stored.
     *
     * @throws IllegalArgumentException when the definition breaks a rule the record cannot express alone
     */
    public static void validate(QuestDefinition draft) {
        Objects.requireNonNull(draft, "draft");
        if (draft.guildScope() && draft.reward().points() == 0) {
            throw new IllegalArgumentException("a guild quest must reward GP");
        }
        if (draft.reward().isEmpty()) {
            throw new IllegalArgumentException("a quest must reward something");
        }
        if (draft.objective().kind() == QuestObjectiveKind.ADMIN && draft.target() > 1 && draft.minContribution() > 0) {
            // An admin-counted guild quest with an eligibility threshold is allowed; nothing to reject here. Kept as a
            // named branch so a future rule has an obvious home.
            return;
        }
    }
}