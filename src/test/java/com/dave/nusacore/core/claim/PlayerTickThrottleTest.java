package com.dave.nusacore.core.claim;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PlayerTickThrottleTest {
    private static final long WINDOW = 10;
    private final UUID player = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private final UUID other = UUID.fromString("99999999-8888-7777-6666-555555555555");
    private final PlayerTickThrottle throttle = new PlayerTickThrottle(WINDOW);

    @Test
    void theFirstRequestIsAlwaysAllowed() {
        assertTrue(throttle.tryAcquire(player, 0));
        assertEquals(1, throttle.size());
    }

    @Test
    void aRepeatInsideTheWindowIsRefusedAndDoesNotExtendIt() {
        assertTrue(throttle.tryAcquire(player, 100));

        assertFalse(throttle.tryAcquire(player, 100), "the same tick is refused");
        assertFalse(throttle.tryAcquire(player, 105), "half the window is refused");
        assertFalse(throttle.tryAcquire(player, 109), "the last tick before the window closes is refused");

        assertTrue(throttle.tryAcquire(player, 110),
                "the window is measured from the last accepted request, not from the last refused one");
    }

    @Test
    void playersDoNotShareAWindow() {
        assertTrue(throttle.tryAcquire(player, 100));
        assertTrue(throttle.tryAcquire(other, 100), "another player is a separate window");
        assertFalse(throttle.tryAcquire(player, 101));
    }

    @Test
    void forgettingAPlayerClearsOnlyThatWindow() {
        assertTrue(throttle.tryAcquire(player, 100));
        assertTrue(throttle.tryAcquire(other, 100));

        throttle.forget(player);

        assertTrue(throttle.tryAcquire(player, 101), "a reconnect is not throttled by the previous session");
        assertFalse(throttle.tryAcquire(other, 101), "the other player's window is untouched");
        assertEquals(2, throttle.size());
    }

    @Test
    void clearDropsEveryWindow() {
        assertTrue(throttle.tryAcquire(player, 100));
        assertTrue(throttle.tryAcquire(other, 100));

        throttle.clear();

        assertEquals(0, throttle.size());
        assertTrue(throttle.tryAcquire(player, 100), "a new session starts clean");
    }

    @Test
    void aZeroWindowAllowsEveryRequest() {
        var unbounded = new PlayerTickThrottle(0);

        assertTrue(unbounded.tryAcquire(player, 5));
        assertTrue(unbounded.tryAcquire(player, 5));
    }

    @Test
    void aNegativeWindowIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> new PlayerTickThrottle(-1));
        assertThrows(NullPointerException.class, () -> throttle.tryAcquire(null, 0));
    }
}
