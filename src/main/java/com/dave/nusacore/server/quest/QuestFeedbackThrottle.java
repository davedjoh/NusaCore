package com.dave.nusacore.server.quest;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Limits the transient quest progress line to one per player per interval.
 *
 * <p>Progress arrives on every matching block break or kill. A chat line for each one would bury everything else, so
 * progress goes to the action bar, and this keeps that line from flickering on every block. Completion feedback does
 * not pass through here: it is rare and belongs in chat.
 *
 * <p>The clock is injected so a test can advance time without sleeping.
 */
final class QuestFeedbackThrottle {
    private final long intervalNanos;
    private final LongSupplier clock;
    private final Map<UUID, Long> lastShown = new ConcurrentHashMap<>();

    QuestFeedbackThrottle(long intervalNanos, LongSupplier clock) {
        if (intervalNanos < 0) {
            throw new IllegalArgumentException("interval cannot be negative");
        }
        this.intervalNanos = intervalNanos;
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** True when a line may be shown now, and records the time when it may. */
    boolean allow(UUID player) {
        long now = clock.getAsLong();
        boolean[] allowed = {false};
        lastShown.compute(player, (ignored, last) -> {
            if (last == null || now - last >= intervalNanos) {
                allowed[0] = true;
                return now;
            }
            return last;
        });
        return allowed[0];
    }

    /** Drops one player's history so a new session starts with a line available. */
    void forget(UUID player) {
        lastShown.remove(player);
    }

    /** How many players currently have a recorded time, for a leak check. */
    int tracked() {
        return lastShown.size();
    }
}
