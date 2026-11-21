package com.dave.nusacore.core.ui;

import java.util.Objects;

/** Client interaction state only. A snapshot is never an acknowledgement of a mutation. */
public final class MenuInteractionState {
    public static final long TIMEOUT_MILLIS = 12_000;
    public enum Form { NONE, UNCLAIM, TRUST, UNTRUST, REMOVE_ADMIN }
    public record Location(String dimension, int chunkX, int chunkZ) { }

    private final long menuId;
    private long revision;
    private Location snapshotLocation;
    private Location liveLocation;
    private boolean stale;
    private long nextRequest;
    private long pendingRequest;
    private long pendingSince;
    private long sentRevision;
    private boolean timedOut;
    private boolean awaitingSnapshot;
    private Form form = Form.NONE;
    private String target = "";
    private int scopeMask = 7;

    public MenuInteractionState(long menuId, long revision, Location location) {
        this.menuId = menuId;
        this.revision = revision;
        this.snapshotLocation = Objects.requireNonNull(location);
        this.liveLocation = location;
    }

    public boolean observeLocation(Location location) {
        liveLocation = location;
        if (Objects.equals(location, snapshotLocation) || stale) return false;
        stale = true;
        clearForm();
        return true;
    }

    public boolean acceptSnapshot(long menu, long newerRevision, Location location) {
        if (menu != menuId || newerRevision <= revision) return false;
        if (!snapshotLocation.equals(location)) clearForm();
        snapshotLocation = location;
        revision = newerRevision;
        stale = !Objects.equals(liveLocation, location);
        if (stale) clearForm();
        if (revision > sentRevision) awaitingSnapshot = false;
        return true;
    }

    public boolean canMutate() { return !stale && pendingRequest == 0 && !awaitingSnapshot; }

    public long beginRequest(long nowMillis) {
        if (!canMutate()) return 0;
        pendingRequest = ++nextRequest;
        pendingSince = nowMillis;
        sentRevision = revision;
        timedOut = false;
        return pendingRequest;
    }

    public boolean acceptResult(long menu, long request, boolean success) {
        if (menu != menuId || request == 0 || request != pendingRequest) return false;
        pendingRequest = 0;
        timedOut = false;
        awaitingSnapshot = success && revision <= sentRevision;
        if (success) clearForm();
        return true;
    }

    public boolean checkTimeout(long nowMillis) {
        if (pendingRequest == 0 || timedOut || nowMillis - pendingSince < TIMEOUT_MILLIS) return false;
        timedOut = true;
        return true;
    }

    public void openForm(Form value, String target) {
        if (!canMutate()) return;
        form = value;
        this.target = Objects.requireNonNull(target);
        scopeMask = 7;
    }

    public void clearForm() { form = Form.NONE; target = ""; scopeMask = 7; }
    public void target(String value) { if (canMutate()) target = Objects.requireNonNull(value); }
    public void toggleScope(int bit) { if (canMutate()) scopeMask ^= bit & 7; }
    public Form form() { return form; }
    public String target() { return target; }
    public int scopeMask() { return scopeMask; }
    public boolean stale() { return stale; }
    public boolean pending() { return pendingRequest != 0; }
    public boolean timedOut() { return timedOut; }
    public boolean awaitingSnapshot() { return awaitingSnapshot; }
}
