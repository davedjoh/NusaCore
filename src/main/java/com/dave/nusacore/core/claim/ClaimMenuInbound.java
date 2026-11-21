package com.dave.nusacore.core.claim;

/**
 * What the client does with one inbound claim-menu snapshot.
 *
 * <p>The order of the checks is the point: a snapshot from another session, or one written by a different protocol
 * version, must be dropped before it can reach the ordering gate. That way a mismatched server can never open or
 * repaint the screen, and the client simply keeps showing "data unavailable" instead of guessing.
 */
public enum ClaimMenuInbound {
    /** Arrived for a connection that has since been replaced. */
    IGNORE_STALE_SESSION,
    /** Written by a build that speaks a different snapshot layout. */
    IGNORE_PROTOCOL,
    /** Rejected by {@link ClaimMenuState}: an older id, or a close for a menu that is already closed. */
    IGNORE_ORDER,
    /** Accepted and opens the screen. */
    OPEN,
    /** Accepted and repaints an already-open screen. */
    UPDATE;

    public static ClaimMenuInbound decide(boolean sameSession, boolean currentProtocol, boolean acceptedByOrder,
            boolean open) {
        if (!sameSession) return IGNORE_STALE_SESSION;
        if (!currentProtocol) return IGNORE_PROTOCOL;
        if (!acceptedByOrder) return IGNORE_ORDER;
        return open ? OPEN : UPDATE;
    }

    /** True when the snapshot may change what the player sees. */
    public boolean renders() {
        return this == OPEN || this == UPDATE;
    }
}
