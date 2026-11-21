package com.dave.nusacore.core.claim;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Tick-window guard for repeated {@code /menu} requests from one player.
 *
 * <p>Without it, holding the key that runs the command (or a client that repeats it) would make the server build and
 * send a snapshot every tick. The window is measured in server ticks, so the guard lives with the tick counter that
 * drives it rather than with the command itself.
 */
public final class MenuOpenThrottle {
    private final Map<UUID, Long> lastRequest = new HashMap<>();
    private final long windowTicks;

    public MenuOpenThrottle(long windowTicks) {
        if (windowTicks < 0) throw new IllegalArgumentException("windowTicks must not be negative");
        this.windowTicks = windowTicks;
    }

    /**
     * Records a request at {@code tick} and answers whether it may proceed.
     *
     * <p>A refused request does not move the window, so a player who repeats the command during the window is still
     * allowed again once the window from the last accepted request has passed.
     */
    public boolean tryAcquire(UUID player, long tick) {
        Objects.requireNonNull(player, "player");
        Long previous = lastRequest.get(player);
        if (previous != null && tick - previous < windowTicks) return false;
        lastRequest.put(player, tick);
        return true;
    }

    /** Drops one player's window, so a reconnect is not throttled by the previous session. */
    public void forget(UUID player) {
        lastRequest.remove(player);
    }

    public void clear() {
        lastRequest.clear();
    }

    public int size() {
        return lastRequest.size();
    }
}
