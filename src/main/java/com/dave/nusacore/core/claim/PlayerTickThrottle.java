package com.dave.nusacore.core.claim;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Per-player request cooldown measured in server ticks. Each caller owns a separate instance. */
public final class PlayerTickThrottle {
    private final Map<UUID, Long> lastRequest = new HashMap<>();
    private final long windowTicks;

    public PlayerTickThrottle(long windowTicks) {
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
