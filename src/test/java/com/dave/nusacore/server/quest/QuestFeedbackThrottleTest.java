package com.dave.nusacore.server.quest;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The progress-line limiter.
 *
 * <p>The rule is deliberately simple: one line per player per interval, and a disconnect drops that player's history so
 * a reconnect starts with a line available. Without it, every block break would repaint the action bar.
 */
class QuestFeedbackThrottleTest {
    private static final UUID PLAYER = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID OTHER = UUID.fromString("22222222-2222-2222-2222-222222222222");

    private long now;
    private final QuestFeedbackThrottle throttle = new QuestFeedbackThrottle(2_000_000_000L, () -> now);

    @Test
    void oneLinePerPlayerPerInterval() {
        assertTrue(throttle.allow(PLAYER), "the first line is always allowed");

        now = 1_000_000_000L;
        assertFalse(throttle.allow(PLAYER), "a second break inside the interval is silent");

        now = 2_000_000_000L;
        assertTrue(throttle.allow(PLAYER), "the line returns when the interval has passed");
    }

    @Test
    void theIntervalIsPerPlayer() {
        assertTrue(throttle.allow(PLAYER));
        assertTrue(throttle.allow(OTHER), "one player's line must not silence another's");
        assertFalse(throttle.allow(PLAYER));
    }

    @Test
    void forgettingAPlayerStartsWithAFreshInterval() {
        assertTrue(throttle.allow(PLAYER));
        assertFalse(throttle.allow(PLAYER));
        assertEquals(1, throttle.tracked());

        throttle.forget(PLAYER);

        assertEquals(0, throttle.tracked(), "a disconnect must not leave an entry behind");
        assertTrue(throttle.allow(PLAYER));
    }
}
