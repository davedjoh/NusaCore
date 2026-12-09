package com.dave.nusacore.core.storage.sqlite;

import com.dave.nusacore.core.identity.PlayerIdentity;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutionException;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The identity store against a real SQLite file.
 *
 * <p>The cases that matter are the ones a stub cannot show: a rename arriving as a new UUID, two simultaneous joins
 * for one player, and a revoke that must leave the player able to register again. Each of those is a database
 * constraint or a transaction boundary, not a branch.
 */
class SqlitePlayerIdentityRepositoryTest {
    private static final Instant T0 = Instant.parse("2026-12-01T00:00:00Z");
    private static final Instant T1 = Instant.parse("2026-12-02T00:00:00Z");
    private static final String CANDIDATE = "NUSA-AAAA-AAAA";

    @TempDir
    Path directory;

    private SqlitePlayerIdentityRepository repository;

    @BeforeEach
    void open() throws Exception {
        repository = SqlitePlayerIdentityRepository.open(directory.resolve("identity.db"), "identity-test");
    }

    @AfterEach
    void close() {
        if (repository != null) repository.close();
    }

    private static UUID uuid(String seed) {
        return UUID.nameUUIDFromBytes(seed.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private Optional<PlayerIdentity> joined(UUID player, String name, String candidate, Instant at)
            throws Exception {
        return repository.touch(player, name, at, candidate).get();
    }

    @Test
    void aNewPlayerGetsTheOfferedIdentity() throws Exception {
        PlayerIdentity identity = joined(uuid("alice"), "Alice", CANDIDATE, T0).orElseThrow();
        assertEquals(CANDIDATE, identity.nusaid());
        assertEquals("Alice", identity.displayName());
        assertTrue(identity.active());
        assertEquals(1, identity.links().size());
        assertTrue(identity.names().contains("alice"));
    }

    @Test
    void joiningAgainKeepsTheSameIdentityAndMovesLastSeen() throws Exception {
        UUID player = uuid("alice");
        joined(player, "Alice", CANDIDATE, T0);
        PlayerIdentity later = joined(player, "Alice", "NUSA-BBBB-BBBB", T1).orElseThrow();
        assertEquals(CANDIDATE, later.nusaid(), "the candidate is for new identities only");
        assertTrue(later.lastSeen().isAfter(T0));
        assertEquals(1, later.links().size(), "the link is updated, not duplicated");
    }

    @Test
    void aRenameIsANewNameOnTheSameIdentityWhileTheUuidHolds() throws Exception {
        UUID player = uuid("alice");
        joined(player, "Alice", CANDIDATE, T0);
        PlayerIdentity renamed = joined(player, "Alicia", CANDIDATE, T1).orElseThrow();
        assertEquals(CANDIDATE, renamed.nusaid());
        assertEquals("Alicia", renamed.displayName());
        assertTrue(renamed.names().contains("alice"), "the old name is kept as history");
        assertTrue(renamed.names().contains("alicia"));
    }

    @Test
    void aMissingNameDoesNotEraseTheLastGoodOne() throws Exception {
        UUID player = uuid("alice");
        joined(player, "Alice", CANDIDATE, T0);
        PlayerIdentity after = joined(player, null, CANDIDATE, T1).orElseThrow();
        assertEquals("Alice", after.displayName());
    }

    @Test
    void aRenameThatChangesTheOfflineUuidGetsTheNewIdentity() throws Exception {
        // This is the real online-mode=false behaviour: the UUID is derived from the name, so a rename arrives as a
        // different player. The old identity keeps its history; the new one starts its own.
        UUID before = uuid("Alice");
        UUID after = uuid("Alicia");
        joined(before, "Alice", CANDIDATE, T0);
        PlayerIdentity fresh = joined(after, "Alicia", "NUSA-BBBB-BBBB", T1).orElseThrow();
        assertNotEquals(CANDIDATE, fresh.nusaid());
        assertEquals("Alicia", fresh.displayName());
    }

    @Test
    void relinkMovesTheAccountToAnExistingIdentity() throws Exception {
        UUID original = uuid("Alice");
        joined(original, "Alice", CANDIDATE, T0);
        UUID renamed = uuid("Alicia");
        joined(renamed, "Alicia", "NUSA-BBBB-BBBB", T1);

        PlayerIdentity repaired = repository.relink(renamed, CANDIDATE, T1).get().orElseThrow();
        assertEquals(CANDIDATE, repaired.nusaid());
        assertTrue(repaired.links().stream().anyMatch(link -> link.playerUuid().equals(renamed)),
                "the renamed account is now attached to the original identity");

        // The original UUID is untouched: this moved the new link, it did not merge wallets.
        PlayerIdentity stillOriginal = repository.find(original).get().orElseThrow();
        assertEquals(CANDIDATE, stillOriginal.nusaid());
    }

    @Test
    void relinkToAnIdentityThatDoesNotExistChangesNothing() throws Exception {
        UUID player = uuid("alice");
        joined(player, "Alice", CANDIDATE, T0);
        assertTrue(repository.relink(player, "NUSA-ZZZZ-ZZZZ", T1).get().isEmpty());
        assertEquals(CANDIDATE, repository.find(player).get().orElseThrow().nusaid());
    }

    @Test
    void aRevokedIdentityStopsResolvingAndThePlayerCanRegisterAgain() throws Exception {
        UUID player = uuid("alice");
        joined(player, "Alice", CANDIDATE, T0);
        assertTrue(repository.revoke(CANDIDATE, T1).get());
        assertTrue(repository.find(player).get().isEmpty(), "a revoked link must not resolve");
        assertTrue(repository.findById(CANDIDATE).get().isPresent(), "the history is kept for an administrator to read");
        assertFalse(repository.findById(CANDIDATE).get().orElseThrow().active());

        PlayerIdentity fresh = joined(player, "Alice", "NUSA-BBBB-BBBB", T1).orElseThrow();
        assertEquals("NUSA-BBBB-BBBB", fresh.nusaid(), "revoking must not lock the player out forever");
    }

    @Test
    void revokingTwiceReportsTheSecondAsNoChange() throws Exception {
        UUID player = uuid("alice");
        joined(player, "Alice", CANDIDATE, T0);
        assertTrue(repository.revoke(CANDIDATE, T1).get());
        assertFalse(repository.revoke(CANDIDATE, T1).get());
    }

    @Test
    void twoSimultaneousJoinsForOnePlayerProduceOneIdentity() throws Exception {
        UUID player = uuid("alice");
        var first = repository.touch(player, "Alice", T0, CANDIDATE);
        var second = repository.touch(player, "Alice", T0, "NUSA-BBBB-BBBB");
        String one = first.get().orElseThrow().nusaid();
        String two = second.get().orElseThrow().nusaid();
        assertEquals(one, two, "both joins must land on the same identity");
        assertEquals(1, repository.findById(one).get().orElseThrow().links().size());
    }

    @Test
    void anIdentitySurvivesAReopen() throws Exception {
        UUID player = uuid("alice");
        joined(player, "Alice", CANDIDATE, T0);
        repository.close();
        repository = SqlitePlayerIdentityRepository.open(directory.resolve("identity.db"), "identity-test");
        assertEquals(CANDIDATE, repository.find(player).get().orElseThrow().nusaid());
    }

    @Test
    void theSchemaRejectsAnIdentityWithABlankName() {
        // The row is read by humans during an incident; a blank display name is a bug, not a state to preserve.
        assertThrows(IllegalArgumentException.class,
                () -> new PlayerIdentity(CANDIDATE, "  ", T0, T0, null, java.util.List.of(), java.util.List.of()));
    }

    @Test
    void anIdentityWithAWellFormedButUnknownIdIsRefused() {
        assertThrows(IllegalArgumentException.class,
                () -> new PlayerIdentity("NOT-AN-ID", "Alice", T0, T0, null, java.util.List.of(),
                        java.util.List.of()));
    }

    @Test
    void closingTwiceIsHarmless() {
        repository.close();
        repository.close();
        assertThrows(ExecutionException.class, () -> repository.find(uuid("alice")).get());
    }

    @Test
    void theRecentListIsMostRecentlySeenFirst() throws Exception {
        joined(uuid("alice"), "Alice", "NUSA-AAAA-AAAA", T0);
        joined(uuid("cici"), "Cici", "NUSA-CCCC-CCCC", T1);
        joined(uuid("bob"), "Bob", "NUSA-BBBB-BBBB", Instant.parse("2026-12-03T00:00:00Z"));

        assertEquals(java.util.List.of("Bob", "Cici", "Alice"),
                repository.recent(10).get().stream().map(PlayerIdentity::displayName).toList());
    }

    @Test
    void theRecentListStopsAtItsLimit() throws Exception {
        joined(uuid("alice"), "Alice", "NUSA-AAAA-AAAA", T0);
        joined(uuid("bob"), "Bob", "NUSA-BBBB-BBBB", T1);

        assertEquals(java.util.List.of("Bob"), repository.recent(1).get().stream()
                .map(PlayerIdentity::displayName).toList());
    }

    @Test
    void aRevokedIdentityIsNotOfferedByTheRecentList() throws Exception {
        joined(uuid("alice"), "Alice", "NUSA-AAAA-AAAA", T0);
        joined(uuid("bob"), "Bob", "NUSA-BBBB-BBBB", T1);
        assertTrue(repository.revoke("NUSA-BBBB-BBBB", T1).get());

        assertEquals(java.util.List.of("Alice"),
                repository.recent(10).get().stream().map(PlayerIdentity::displayName).toList());
    }

    @Test
    void theRecentListCarriesTheLinkAPickerWouldFillIn() throws Exception {
        UUID player = uuid("alice");
        joined(player, "Alice", "NUSA-AAAA-AAAA", T0);

        PlayerIdentity listed = repository.recent(10).get().get(0);

        assertEquals(player, listed.links().get(0).playerUuid());
        assertEquals("NUSA-AAAA-AAAA", listed.nusaid());
    }
}
