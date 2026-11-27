package com.dave.nusacore.core.claim;

import com.dave.nusacore.core.cache.ClaimCache;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.storage.sqlite.SqliteClaimRepository;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Claims and trust survive a real restart, through the production SQLite repository and the production service.
 *
 * <p>Each half of a test is a fresh repository, store, cache, and service over the same database file, which is what
 * a server restart produces. Nothing here is mocked: the point is the round trip through the schema and codec.
 */
class ClaimRestartTest {
    private static final UUID OWNER = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private static final UUID FRIEND = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");
    private static final Instant CREATED = Instant.parse("2026-01-02T03:04:05.123456789Z");
    private static final ClaimKey CLAIMED = ClaimKey.fromChunk("minecraft:overworld", -3, 42);
    private static final ClaimKey OTHER = ClaimKey.fromChunk("minecraft:the_nether", -3, 42);
    private static final String WORKER = "nusacore-claim-restart-test";
    private static final Clock CLOCK = Clock.fixed(CREATED, ZoneOffset.UTC);

    @TempDir
    Path directory;

    @Test
    void aClaimWithScopedTrustAndNoExpirySurvivesARestart() throws Exception {
        Path file = directory.resolve("claims.db");

        try (SqliteClaimRepository repository = SqliteClaimRepository.open(file, WORKER)) {
            ClaimService service = serviceOver(repository);
            assertTrue(service.claimPlayer(OWNER, CLAIMED).join().ok());
            assertTrue(service.trust(OWNER, CLAIMED, FRIEND,
                    Set.of(TrustedPermission.BUILD, TrustedPermission.USE)).join().ok());
        }

        try (SqliteClaimRepository reopened = SqliteClaimRepository.open(file, WORKER)) {
            ClaimCache cache = new ClaimCache();
            ClaimService service = loadedService(reopened, cache);
            assertTrue(service.ready());

            Claim loaded = cache.get(CLAIMED).orElseThrow();
            assertEquals(ClaimOwner.player(OWNER), loaded.owner());
            assertEquals(Set.of(TrustedPermission.BUILD, TrustedPermission.USE),
                    loaded.trustedPermissions(FRIEND));
            assertNull(loaded.expiresAt(), "an expiry is never invented, so it is still null after a restart");
            assertEquals(CREATED, loaded.createdAt());
        }
    }

    @Test
    void theAllowanceAndTheStoredClaimSurviveARestart() throws Exception {
        Path file = directory.resolve("cap.db");

        try (SqliteClaimRepository repository = SqliteClaimRepository.open(file, WORKER)) {
            assertTrue(serviceOver(repository).claimPlayer(OWNER, CLAIMED).join().ok());
        }

        try (SqliteClaimRepository reopened = SqliteClaimRepository.open(file, WORKER)) {
            ClaimCache cache = new ClaimCache();
            ClaimService service = loadedService(reopened, cache);
            assertTrue(service.ownsAnyClaim(OWNER), "the restarted view knows the player already owns land");
            assertEquals(256, service.claimedBlocks(OWNER), "the restarted view spends the same allowance");

            // The allowance is an area budget, not one claim, so a second claim is allowed.
            assertTrue(service.claimPlayer(OWNER, OTHER).join().ok());
            assertEquals(2, cache.size());
        }
    }

    @Test
    void anUnclaimedChunkIsGoneAfterARestart() throws Exception {
        Path file = directory.resolve("unclaim.db");

        try (SqliteClaimRepository repository = SqliteClaimRepository.open(file, WORKER)) {
            ClaimService service = serviceOver(repository);
            assertTrue(service.claimPlayer(OWNER, CLAIMED).join().ok());
            assertTrue(service.unclaimPlayer(OWNER, CLAIMED).join().ok());
        }

        try (SqliteClaimRepository reopened = SqliteClaimRepository.open(file, WORKER)) {
            ClaimCache cache = new ClaimCache();
            ClaimService service = loadedService(reopened, cache);
            assertTrue(cache.get(CLAIMED).isEmpty());
            assertFalse(service.ownsAnyClaim(OWNER), "the player's free claim was really released");
            assertTrue(service.claimPlayer(OWNER, OTHER).join().ok(), "and can be used again");
        }
    }

    @Test
    void theStoredRowHasANullExpiryAndTheExpectedKey() throws Exception {
        Path file = directory.resolve("row.db");

        try (SqliteClaimRepository repository = SqliteClaimRepository.open(file, WORKER)) {
            assertTrue(serviceOver(repository).claimPlayer(OWNER, CLAIMED).join().ok());
        }

        try (Connection connection = com.dave.nusacore.core.storage.sqlite.SqliteDataSourceFactory
                .create(file).getConnection();
                Statement statement = connection.createStatement();
                ResultSet row = statement.executeQuery(
                        "SELECT dimension, min_x, min_z, max_x, max_z, owner_kind, owner_uuid, expires_at FROM claims")) {
            assertTrue(row.next(), "exactly one claim row");
            assertEquals("minecraft:overworld", row.getString("dimension"));
            assertEquals(-48, row.getInt("min_x"));
            assertEquals(672, row.getInt("min_z"));
            assertEquals(-33, row.getInt("max_x"));
            assertEquals(687, row.getInt("max_z"));
            assertEquals("player", row.getString("owner_kind"));
            assertEquals(OWNER.toString(), row.getString("owner_uuid"));
            assertNull(row.getString("expires_at"), "no currency or expiry policy exists in this slice");
            assertFalse(row.next(), "no second claim row");
        }
    }

    private static ClaimService serviceOver(SqliteClaimRepository repository) {
        ClaimStore store = storeOver(repository, new ClaimCache());
        assertTrue(store.load().join().ok());
        return new ClaimService(store, CLOCK);
    }

    /** A service over a freshly reopened repository, with the production initial load already applied. */
    private static ClaimService loadedService(SqliteClaimRepository repository, ClaimCache cache) {
        ClaimStore store = storeOver(repository, cache);
        assertTrue(store.load().join().ok(), "the reopened database must load");
        ClaimService service = new ClaimService(store, CLOCK);
        assertTrue(service.ready(), "a successful load makes the claim view ready");
        return service;
    }

    private static ClaimStore storeOver(SqliteClaimRepository repository, ClaimCache cache) {
        Executor direct = Runnable::run;
        return new ClaimStore(repository, cache, direct);
    }

    @Test
    void theServiceReportsReadinessSeparatelyFromWilderness() {
        ClaimCache cache = new ClaimCache();
        ClaimStore store = new ClaimStore(new EmptyRepository(), cache, Runnable::run);
        ClaimService service = new ClaimService(store, CLOCK);

        assertEquals(Messages.CLAIM_READY_LOADING, service.positionState(CLAIMED).messageKey(),
                "before the load, a chunk is unknown, not unclaimed");
        assertTrue(store.load().join().ok());
        assertEquals(Messages.CLAIM_OWNED_NONE, service.positionState(CLAIMED).messageKey(),
                "after a successful load, an empty chunk really is unclaimed");

        store.markUnavailable();
        assertEquals(Messages.CLAIM_READY_UNAVAILABLE, service.positionState(CLAIMED).messageKey(),
                "a store that will never load never reports wilderness");
        assertFalse(service.ready());
    }

    /** A repository with no claims, for the readiness test only. */
    private static final class EmptyRepository implements com.dave.nusacore.core.storage.ClaimRepository {
        @Override
        public java.util.concurrent.CompletableFuture<
                com.dave.nusacore.core.storage.StorageResult<Claim>> find(ClaimKey key) {
            return java.util.concurrent.CompletableFuture.completedFuture(
                    com.dave.nusacore.core.storage.StorageResult.failure(
                            com.dave.nusacore.core.storage.StorageFailure.NOT_FOUND, "missing"));
        }

        @Override
        public java.util.concurrent.CompletableFuture<
                com.dave.nusacore.core.storage.StorageResult<ClaimSnapshot>> loadAll() {
            return java.util.concurrent.CompletableFuture.completedFuture(
                    com.dave.nusacore.core.storage.StorageResult.success(
                            new ClaimSnapshot(List.of(), List.of())));
        }

        @Override
        public java.util.concurrent.CompletableFuture<
                com.dave.nusacore.core.storage.StorageResult<Void>> create(Claim claim) {
            return java.util.concurrent.CompletableFuture.completedFuture(
                    com.dave.nusacore.core.storage.StorageResult.done());
        }

        @Override
        public java.util.concurrent.CompletableFuture<
                com.dave.nusacore.core.storage.StorageResult<Void>> update(Claim claim) {
            return java.util.concurrent.CompletableFuture.completedFuture(
                    com.dave.nusacore.core.storage.StorageResult.done());
        }

        @Override
        public java.util.concurrent.CompletableFuture<
                com.dave.nusacore.core.storage.StorageResult<Void>> delete(ClaimKey key) {
            return java.util.concurrent.CompletableFuture.completedFuture(
                    com.dave.nusacore.core.storage.StorageResult.done());
        }

        @Override
        public void close() {
        }
    }
}
