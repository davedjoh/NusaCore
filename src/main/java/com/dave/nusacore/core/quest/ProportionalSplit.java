package com.dave.nusacore.core.quest;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Splits one integer total across weighted recipients with deterministic integer rounding.
 *
 * <p>This is the arithmetic GQ-030 asks for: an ideal share is {@code total * weight / sum(weight)}, and a payment must
 * be an integer. Flooring every share leaves a remainder, so the remainder is handed out one unit at a time to the
 * largest fractional parts, with the lower player UUID as the tie-breaker. Two servers running the same completion
 * therefore produce the same split, which is what makes the allocation auditable.
 *
 * <p>The same function distributes a stackable item pool (GQ-032). A non-stackable entry is never split: the caller
 * passes one unit per award instead.
 */
public final class ProportionalSplit {
    /**
     * Largest total or weight sum accepted.
     *
     * <p>The product {@code total * weight} must fit in a {@code long}, so both sides are bounded well below the point
     * where {@code 1e9 * 1e9} would overflow.
     */
    public static final long MAX_TOTAL = 1_000_000_000L;

    private ProportionalSplit() {
    }

    /**
     * Splits {@code total} across {@code weights}.
     *
     * @param total the amount to divide, 0 or more
     * @param weights the weight of each recipient; entries with a weight of 0 or less are ignored
     * @return the share of every included recipient, in the same iteration order as {@code weights}; every value is
     *     0 or more and the values sum to {@code total}
     * @throws IllegalArgumentException when {@code total} or the weight sum is out of the supported range
     */
    public static Map<UUID, Long> split(long total, Map<UUID, Long> weights) {
        Objects.requireNonNull(weights, "weights");
        if (total < 0 || total > MAX_TOTAL) {
            throw new IllegalArgumentException("total must be between 0 and " + MAX_TOTAL);
        }
        List<Map.Entry<UUID, Long>> eligible = new ArrayList<>();
        long sum = 0;
        for (Map.Entry<UUID, Long> entry : weights.entrySet()) {
            Objects.requireNonNull(entry.getKey(), "recipient");
            long weight = entry.getValue() == null ? 0L : entry.getValue();
            if (weight > 0) {
                eligible.add(Map.entry(entry.getKey(), weight));
                sum += weight;
            }
        }
        if (sum > MAX_TOTAL) {
            throw new IllegalArgumentException("weight sum exceeds " + MAX_TOTAL);
        }
        Map<UUID, Long> shares = new LinkedHashMap<>();
        if (eligible.isEmpty() || total == 0) {
            for (Map.Entry<UUID, Long> entry : eligible) {
                shares.put(entry.getKey(), 0L);
            }
            return shares;
        }

        long assigned = 0;
        long[] remainders = new long[eligible.size()];
        for (int index = 0; index < eligible.size(); index++) {
            long weight = eligible.get(index).getValue();
            long exact = total * weight;
            long base = exact / sum;
            remainders[index] = exact % sum;
            shares.put(eligible.get(index).getKey(), base);
            assigned += base;
        }

        long leftover = total - assigned;
        if (leftover > 0) {
            // Largest remainder first, then the lower UUID, so the result never depends on map iteration order.
            List<Integer> order = new ArrayList<>();
            for (int index = 0; index < eligible.size(); index++) {
                order.add(index);
            }
            order.sort(Comparator
                    .comparingLong((Integer index) -> remainders[index]).reversed()
                    .thenComparing(index -> eligible.get(index).getKey()));
            for (int position = 0; position < leftover; position++) {
                Integer index = order.get(position % order.size());
                UUID recipient = eligible.get(index).getKey();
                shares.put(recipient, shares.get(recipient) + 1);
            }
        }
        return shares;
    }

    /**
     * The number of whole units one recipient receives from a pool, using the same rounding as {@link #split}.
     *
     * <p>Provided for a caller that only needs one recipient's figure, for example to render a preview.
     */
    public static long shareOf(long total, long weight, long weightSum) {
        if (total <= 0 || weight <= 0 || weightSum <= 0) {
            return 0;
        }
        return total * weight / weightSum;
    }
}