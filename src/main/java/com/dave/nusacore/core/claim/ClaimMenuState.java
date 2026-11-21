package com.dave.nusacore.core.claim;

/** Session-local ordering gate. A closed screen cannot be reopened by an in-flight update. */
public final class ClaimMenuState {
    private long current;
    private long closed;

    public boolean accept(long menuId, boolean open) {
        if (menuId <= closed || menuId < current) return false;
        if (menuId != current && !open) return false;
        current = menuId;
        return true;
    }

    public void close(long id) { closed = Math.max(closed, id); }

    public void reset() {
        current = 0;
        closed = 0;
    }
}
