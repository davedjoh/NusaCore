package com.dave.nusacore.core.claim;

import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class ClaimMenuViewTest {
    private final UUID owner = UUID.randomUUID();
    private final UUID viewer = UUID.randomUUID();
    private final Claim claim = Claim.created(ClaimKey.fromChunk("minecraft:overworld", -1, 0),
            ClaimOwner.player(owner), Instant.EPOCH);

    @Test void readinessMustPrecedeWildernessOrOwnership() {
        var unknown = ClaimMenuView.unknown(-1, 0);
        assertEquals(ClaimMenuView.Status.UNKNOWN, unknown.status());
        assertEquals(0L, unknown.createdAtEpochSecond());
        assertNull(unknown.expiresAtEpochSecond());
        assertTrue(unknown.trusted().isEmpty());
    }
    @Test void viewCarriesTheChunkItDescribes() {
        var view = new ClaimMenuView(ClaimMenuView.Status.WILDERNESS, "", -12, 7, 0L, null, List.of(),
                Set.of(), 0, false, Set.of(MenuAction.CLAIM), "");
        assertEquals(-12, view.chunkX());
        assertEquals(7, view.chunkZ());
        assertEquals("-12, 7", view.coordinates());
    }
    @Test void scopesOfIsEmptyForWildernessAndShowsTrust() {
        assertTrue(ClaimMenuView.scopesOf(null, viewer).isEmpty());
        var trusted = claim.withTrust(viewer, Set.of(TrustedPermission.BUILD));
        assertEquals(Set.of(TrustedPermission.BUILD), ClaimMenuView.scopesOf(trusted, viewer));
        assertTrue(ClaimMenuView.scopesOf(trusted, UUID.randomUUID()).isEmpty());
    }
    @Test void trustedListIsOnlyReadableByOwnerOrAdmin() {
        var trusted = claim.withTrust(viewer, Set.of(TrustedPermission.USE));
        var names = ClaimMenuView.NameResolver.rawUuids();
        assertTrue(ClaimMenuView.canReadTrusted(ClaimMenuView.Status.OWN));
        assertFalse(ClaimMenuView.canReadTrusted(ClaimMenuView.Status.ADMIN));
        assertFalse(ClaimMenuView.canReadTrusted(ClaimMenuView.Status.OTHER));
        assertEquals(1, ClaimMenuView.trustedFor(trusted, ClaimMenuView.Status.OWN, owner, names).size());
        assertTrue(ClaimMenuView.trustedFor(trusted, ClaimMenuView.Status.OTHER, viewer, names).isEmpty(),
                "a non-owner never receives the list, not even an empty-looking one");
        assertTrue(ClaimMenuView.trustedFor(trusted, ClaimMenuView.Status.OWN, viewer, names).isEmpty(),
                "the actual owner UUID matters, not a supplied status");
        var adminLand = Claim.created(claim.key(), ClaimOwner.ADMIN, Instant.EPOCH)
                .withTrust(viewer, Set.of(TrustedPermission.USE));
        assertTrue(ClaimMenuView.trustedFor(adminLand, ClaimMenuView.Status.ADMIN, viewer, names).isEmpty());
        assertEquals(1, ClaimMenuView.trustedFor(adminLand, ClaimMenuView.Status.ADMIN, viewer, names, true).size());
    }
    @Test void trustedNamesAreBoundedAndSorted() {
        var second = UUID.randomUUID();
        var claim = this.claim.withTrust(viewer, Set.of(TrustedPermission.BUILD))
                .withTrust(second, Set.of(TrustedPermission.USE));
        var names = new ClaimMenuView.NameResolver() {
            @Override public String nameOf(UUID id) { return id.equals(second) ? "zoe" : "amy"; }
            @Override public boolean isOnline(UUID id) { return id.equals(second); }
        };
        var list = ClaimMenuView.trustedFor(claim, ClaimMenuView.Status.OWN, owner, names);
        assertEquals(List.of("amy", "zoe"), list.stream().map(ClaimMenuView.TrustedEntry::name).toList());
        assertFalse(list.get(0).online());
        assertTrue(list.get(1).online());
        assertEquals(Set.of(TrustedPermission.USE), list.get(1).scopes());
        assertEquals(second, list.get(1).playerId());
    }
    @Test void trustedNameIsTrimmedNotRejectedAtSnapshotTime() {
        var names = new ClaimMenuView.NameResolver() {
            @Override public String nameOf(UUID id) { return "n".repeat(90); }
            @Override public boolean isOnline(UUID id) { return false; }
        };
        var claim = this.claim.withTrust(viewer, Set.of(TrustedPermission.BUILD));
        var list = ClaimMenuView.trustedFor(claim, ClaimMenuView.Status.OWN, owner, names);
        assertEquals(ClaimMenuView.TrustedEntry.MAX_NAME, list.get(0).name().length());
        assertEquals(viewer, list.get(0).playerId(), "untrust uses the UUID, not the truncated label");
    }
    @Test void expiresAtStaysNullUntilAPolicySetsIt() {
        var view = new ClaimMenuView(ClaimMenuView.Status.OWN, owner.toString(), 0, 0, 100L, null,
                List.of(), Set.of(), 1, true, Set.of(MenuAction.UNCLAIM), "");
        assertNull(view.expiresAtEpochSecond(), "no expiry policy exists, so the snapshot must not invent a date");
    }
    @Test void rejectsImpossibleViews() {
        assertThrows(IllegalArgumentException.class,
                () -> new ClaimMenuView(ClaimMenuView.Status.OTHER, "x".repeat(65), 0, 0, 0L, null, List.of(),
                        Set.of(), 0, false, Set.of(), ""));
        assertThrows(IllegalArgumentException.class,
                () -> new ClaimMenuView(ClaimMenuView.Status.OWN, "", 0, 0, 0L, 5L, List.of(), Set.of(), 0, false,
                        Set.of(), ""));
        assertThrows(IllegalArgumentException.class,
                () -> new ClaimMenuView.TrustedEntry("n".repeat(33), Set.of(), false, viewer));
        assertThrows(IllegalArgumentException.class,
                () -> new ClaimMenuView.TrustedEntry(" ", Set.of(), false, viewer));
    }
    @Test void adminLandStatusDoesNotGrantViewerCredentials() {
        var view = new ClaimMenuView(ClaimMenuView.Status.ADMIN, "", 0, 0, 0, null, List.of(), Set.of(), 0,
                false, Set.of(), "");
        assertFalse(view.canManage());
        assertFalse(view.canReadTrusted());
        assertTrue(view.allowedActions().isEmpty());
    }
    @Test void closedAndOlderUpdatesCannotReopenMenu() {
        var state = new ClaimMenuState();
        assertFalse(state.accept(1, false));
        assertTrue(state.accept(1, true));
        assertTrue(state.accept(1, false));
        state.close(1);
        assertFalse(state.accept(1, false));
        assertFalse(state.accept(1, true));
        assertTrue(state.accept(2, true));
        state.close(1);
        assertTrue(state.accept(2, false));
        state.reset();
        assertFalse(state.accept(2, false));
        assertTrue(state.accept(1, true));
    }
}
