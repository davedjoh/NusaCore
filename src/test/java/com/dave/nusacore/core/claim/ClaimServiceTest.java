package com.dave.nusacore.core.claim;

import com.dave.nusacore.core.cache.ClaimCache;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.storage.ClaimRepository;
import com.dave.nusacore.core.storage.StorageFailure;
import com.dave.nusacore.core.storage.StorageResult;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The claim rules above the store: one free chunk per player across every dimension, owner-only management, scoped
 * trust, administrator exemption, and the coordination that keeps those true under concurrent requests.
 *
 * <p>These tests drive the production {@link ClaimService} over a {@link ClaimStore} and a {@link ClaimCache}. The
 * repository is a controllable fake, because the point of each test is the ordering the service imposes around it:
 * when a write is allowed to hang, a second request must not slip in, and when a write fails, the cache must not move.
 */
class ClaimServiceTest {
    private static final UUID OWNER = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private static final UUID OTHER = UUID.fromString("99999999-8888-7777-6666-555555555555");
    private static final UUID FRIEND = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-01-02T03:04:05Z"), ZoneOffset.UTC);

    private static final ClaimKey OVERWORLD = ClaimKey.fromChunk("minecraft:overworld", 0, 0);
    private static final ClaimKey OVERWORLD_FAR = ClaimKey.fromChunk("minecraft:overworld", 40, -7);
    private static final ClaimKey NETHER = ClaimKey.fromChunk("minecraft:the_nether", 40, -7);

    private final FakeRepository repository = new FakeRepository();
    private final ClaimCache cache = new ClaimCache();
    private final ClaimStore store = new ClaimStore(repository, cache, Runnable::run);
    private final ClaimService service = new ClaimService(store, CLOCK);

    @Test
    void inspectionReportsLoadingAndUnavailableInsteadOfWilderness() {
        assertEquals(Messages.CLAIM_READY_LOADING, service.inspectMessage(OVERWORLD, OWNER));
        seed(Claim.created(OVERWORLD, ClaimOwner.player(OWNER), CLOCK.instant()));
        store.markUnavailable();
        assertEquals(Messages.CLAIM_READY_UNAVAILABLE, service.inspectMessage(OVERWORLD, OWNER));
    }

    @Test
    void inspectionReportsOwnershipForTheTargetDimensionWithoutWriting() {
        seed(Claim.created(OVERWORLD_FAR, ClaimOwner.player(OWNER), CLOCK.instant())
                        .withTrust(FRIEND, Set.of(TrustedPermission.BUILD)),
                Claim.created(NETHER, ClaimOwner.ADMIN, CLOCK.instant()));

        assertEquals(Messages.CLAIM_OWNED_NONE, service.inspectMessage(OVERWORLD, OWNER));
        assertEquals(Messages.CLAIM_INSPECT_OWN, service.inspectMessage(OVERWORLD_FAR, OWNER));
        assertEquals(Messages.CLAIM_INSPECT_OTHER, service.inspectMessage(OVERWORLD_FAR, FRIEND));
        assertEquals(Messages.CLAIM_INSPECT_OTHER, service.inspectMessage(OVERWORLD_FAR, OTHER));
        assertEquals(Messages.CLAIM_OWNED_ADMIN, service.inspectMessage(NETHER, OWNER));
        assertEquals(List.of("load:ready"), repository.log());
    }

    @Test
    void aSuspendedClaimSaysSoInsteadOfLookingNormal() {
        seed(Claim.created(OVERWORLD, ClaimOwner.player(OWNER), CLOCK.instant()));
        ClaimService guarded = new ClaimService(store, CLOCK, key -> key.equals(OVERWORLD),
                key -> OptionalLong.empty());

        ClaimService.PositionState state = guarded.positionState(OVERWORLD);

        assertTrue(state.suspended(), "GQ-050: the state is visible where the player looks");
        assertEquals(Messages.CLAIM_OWNED, state.messageKey());
        assertEquals(Messages.CLAIM_INSPECT_SUSPENDED, guarded.inspectMessage(OVERWORLD, OWNER),
                "suspension outranks ownership in the stick reply");
        assertEquals(Messages.CLAIM_INSPECT_SUSPENDED, guarded.inspectMessage(OVERWORLD, OTHER));
        assertFalse(service.positionState(OVERWORLD).suspended(), "an unsuspended claim is unchanged");
        assertEquals(Messages.CLAIM_INSPECT_OWN, service.inspectMessage(OVERWORLD, OWNER));
    }

    @Test
    void aClaimWithArrearsCannotBeReleased() {
        seed(Claim.created(OVERWORLD, ClaimOwner.player(OWNER), CLOCK.instant()));
        ClaimService guarded = new ClaimService(store, CLOCK, key -> true, key -> OptionalLong.of(1_200));

        ClaimResult result = guarded.unclaimPlayer(OWNER, OVERWORLD).join();

        assertEquals(Messages.CLAIM_UNCLAIM_ARREARS, result.messageKey());
        assertArrayEquals(new Object[] {1_200L}, result.arguments());
        assertNotNull(cache.get(OVERWORLD).orElseThrow(), "a refused release must leave the claim in place");
        assertFalse(repository.log().contains("delete:" + OVERWORLD), "a refused release must not write");
    }

    @Test
    void aClaimWithNoArrearsOrAnUnavailableTaxViewCanBeReleased() {
        seed(Claim.created(OVERWORLD, ClaimOwner.player(OWNER), CLOCK.instant()));
        ClaimService settled = new ClaimService(store, CLOCK, key -> true, key -> OptionalLong.of(0));
        assertTrue(settled.unclaimPlayer(OWNER, OVERWORLD).join().ok());

        seed(Claim.created(OVERWORLD, ClaimOwner.player(OWNER), CLOCK.instant()));
        ClaimService unknown = new ClaimService(store, CLOCK, key -> true, key -> OptionalLong.empty());
        assertTrue(unknown.unclaimPlayer(OWNER, OVERWORLD).join().ok(),
                "a tax outage must not freeze claim management");
    }

    // -------------------------------------------------------------------------------------------------------
    // One free chunk per player, across every dimension
    // -------------------------------------------------------------------------------------------------------

    @Test
    void aPlayerClaimsOneChunkAndTheClaimReachesTheCacheOnlyAfterTheCommit() {
        loadEmpty();

        ClaimResult result = service.claimPlayer(OWNER, OVERWORLD).join();

        assertTrue(result.ok(), "the first claim succeeds");
        assertEquals(Messages.CLAIM_CREATED_FREE, result.messageKey());
        Claim stored = cache.get(OVERWORLD).orElseThrow();
        assertEquals(ClaimOwner.player(OWNER), stored.owner());
        assertNull(stored.expiresAt(), "no expiry policy exists yet, so a claim never expires");
        assertEquals(CLOCK.instant(), stored.createdAt());
        assertEquals(List.of("load:ready", "create:" + OVERWORLD), repository.log());
    }

    @Test
    void aSecondClaimIsAllowedWhileTheFreeAllowanceLasts() {
        loadEmpty();
        assertTrue(service.claimPlayer(OWNER, OVERWORLD).join().ok());

        ClaimResult sameDimension = service.claimPlayer(OWNER, OVERWORLD_FAR).join();
        ClaimResult otherDimension = service.claimPlayer(OWNER, NETHER).join();

        assertEquals(Messages.CLAIM_CREATED_FREE, sameDimension.messageKey());
        assertEquals(Messages.CLAIM_CREATED_FREE, otherDimension.messageKey(),
                "the allowance is an area budget, so a claim in another dimension spends the same budget");
        assertTrue(cache.get(OVERWORLD_FAR).isPresent());
        assertTrue(cache.get(NETHER).isPresent());
    }

    @Test
    void aPlayerMayClaimAgainAfterUnclaiming() {
        loadEmpty();
        assertTrue(service.claimPlayer(OWNER, OVERWORLD).join().ok());
        assertTrue(service.unclaimPlayer(OWNER, OVERWORLD).join().ok());

        ClaimResult again = service.claimPlayer(OWNER, NETHER).join();

        assertTrue(again.ok());
        assertEquals(ClaimOwner.player(OWNER), cache.get(NETHER).orElseThrow().owner());
    }

    @Test
    void twoPlayersCannotClaimTheSameChunk() {
        loadEmpty();
        assertTrue(service.claimPlayer(OWNER, OVERWORLD).join().ok());

        ClaimResult second = service.claimPlayer(OTHER, OVERWORLD).join();

        assertEquals(Messages.CLAIM_CHUNK_TAKEN, second.messageKey());
        assertEquals(ClaimOwner.player(OWNER), cache.get(OVERWORLD).orElseThrow().owner());
    }

    // -------------------------------------------------------------------------------------------------------
    // Commit before cache, and failures never activate a cache entry
    // -------------------------------------------------------------------------------------------------------

    @Test
    void aFailedCreateLeavesTheCacheEmptyAndDoesNotConsumeTheFreeClaim() {
        loadEmpty();
        repository.nextCreateFailure = StorageFailure.FAILURE;

        ClaimResult failed = service.claimPlayer(OWNER, OVERWORLD).join();

        assertEquals(Messages.CLAIM_STORAGE_ERROR, failed.messageKey());
        assertTrue(cache.get(OVERWORLD).isEmpty(), "a failed commit must never appear in the cache");

        repository.nextCreateFailure = null;
        ClaimResult retried = service.claimPlayer(OWNER, OVERWORLD).join();

        assertTrue(retried.ok(), "the failed attempt must not be treated as an owned claim");
    }

    @Test
    void aDuplicateFromStorageIsReportedAsTakenAndLeavesTheCacheAlone() {
        loadEmpty();
        repository.nextCreateFailure = StorageFailure.DUPLICATE_KEY;

        ClaimResult result = service.claimPlayer(OWNER, OVERWORLD).join();

        assertEquals(Messages.CLAIM_CHUNK_TAKEN, result.messageKey());
        assertTrue(cache.get(OVERWORLD).isEmpty());
    }

    @Test
    void aClosedStoreIsReportedAsUnavailableRatherThanAsAStorageError() {
        loadEmpty();
        repository.nextCreateFailure = StorageFailure.CLOSED;

        assertEquals(Messages.CLAIM_STORAGE_UNAVAILABLE, service.claimPlayer(OWNER, OVERWORLD).join().messageKey());
    }

    @Test
    void aFailedTrustWriteLeavesThePreviousTrustInTheCache() {
        seed(Claim.created(OVERWORLD, ClaimOwner.player(OWNER), CLOCK.instant()));
        repository.nextUpdateFailure = StorageFailure.FAILURE;

        ClaimResult result = service.trust(OWNER, OVERWORLD, FRIEND, Set.of(TrustedPermission.BUILD)).join();

        assertEquals(Messages.CLAIM_STORAGE_ERROR, result.messageKey());
        assertTrue(cache.get(OVERWORLD).orElseThrow().trusted().isEmpty(),
                "the cache must still hold the committed claim, without the failed grant");
    }

    // -------------------------------------------------------------------------------------------------------
    // Management is owner-only
    // -------------------------------------------------------------------------------------------------------

    @Test
    void aTrustedPlayerCannotManageAndANonOwnerCannotUnclaim() {
        seed(Claim.created(OVERWORLD, ClaimOwner.player(OWNER), CLOCK.instant())
                .withTrust(FRIEND, Set.of(TrustedPermission.BUILD, TrustedPermission.CONTAINERS,
                        TrustedPermission.USE)));

        assertEquals(Messages.CLAIM_NOT_OWNER,
                service.trust(FRIEND, OVERWORLD, FRIEND, Set.of(TrustedPermission.BUILD)).join().messageKey());
        assertEquals(Messages.CLAIM_NOT_OWNER,
                service.untrust(FRIEND, OVERWORLD, FRIEND).join().messageKey());
        assertEquals(Messages.CLAIM_NOT_OWNER,
                service.unclaimPlayer(FRIEND, OVERWORLD).join().messageKey());

        assertNotNull(cache.get(OVERWORLD).orElseThrow(), "a trusted player cannot remove the claim");
        assertEquals(Set.of(TrustedPermission.BUILD, TrustedPermission.CONTAINERS, TrustedPermission.USE),
                cache.get(OVERWORLD).orElseThrow().trustedPermissions(FRIEND));
    }

    @Test
    void aPlayerCannotUnclaimAChunkTheyDoNotOwn() {
        seed(Claim.created(OVERWORLD, ClaimOwner.player(OWNER), CLOCK.instant()));

        assertEquals(Messages.CLAIM_NOT_OWNER, service.unclaimPlayer(OTHER, OVERWORLD).join().messageKey());
        assertNotNull(cache.get(OVERWORLD).orElseThrow());
    }

    @Test
    void anOwnerCannotTrustThemselves() {
        seed(Claim.created(OVERWORLD, ClaimOwner.player(OWNER), CLOCK.instant()));

        ClaimResult result = service.trust(OWNER, OVERWORLD, OWNER, Set.of(TrustedPermission.BUILD)).join();

        assertEquals(Messages.CLAIM_TRUST_SELF, result.messageKey());
        assertTrue(cache.get(OVERWORLD).orElseThrow().trusted().isEmpty());
    }

    @Test
    void claimingAnAlreadyClaimedChunkReportsItAsTakenEvenForTheOwner() {
        seed(Claim.created(OVERWORLD, ClaimOwner.player(OWNER), CLOCK.instant()));

        assertEquals(Messages.CLAIM_CHUNK_TAKEN, service.claimPlayer(OWNER, OVERWORLD).join().messageKey());
    }

    // -------------------------------------------------------------------------------------------------------
    // Administrator claims are exempt and separate from player claims
    // -------------------------------------------------------------------------------------------------------

    @Test
    void administratorClaimsAreNotLimitedByThePlayerAllowance() {
        loadEmpty();
        assertTrue(service.claimPlayer(OWNER, OVERWORLD).join().ok());

        assertTrue(service.claimAdmin(OVERWORLD_FAR).join().ok());
        assertTrue(service.claimAdmin(NETHER).join().ok());
        assertTrue(service.claimPlayer(OTHER, ClaimKey.fromChunk("minecraft:overworld", 90, 90)).join().ok());

        assertEquals(ClaimOwner.ADMIN, cache.get(OVERWORLD_FAR).orElseThrow().owner());
        assertEquals(ClaimOwner.ADMIN, cache.get(NETHER).orElseThrow().owner());
        assertNull(cache.get(OVERWORLD_FAR).orElseThrow().expiresAt());
    }

    @Test
    void administratorRemovalWorksOnPlayerAndAdministratorClaims() {
        seed(Claim.created(OVERWORLD, ClaimOwner.player(OWNER), CLOCK.instant()));
        assertTrue(service.claimAdmin(OVERWORLD_FAR).join().ok());

        assertTrue(service.removeAdmin(OVERWORLD).join().ok());
        assertTrue(service.removeAdmin(OVERWORLD_FAR).join().ok());

        assertTrue(cache.get(OVERWORLD).isEmpty());
        assertTrue(cache.get(OVERWORLD_FAR).isEmpty());
        assertEquals(Messages.CLAIM_NOT_CLAIMED, service.removeAdmin(OVERWORLD).join().messageKey());
    }

    // -------------------------------------------------------------------------------------------------------
    // Scoped trust
    // -------------------------------------------------------------------------------------------------------

    @Test
    void aBareTrustGrantsEveryAccessScopeAndNoManagementScope() {
        seed(Claim.created(OVERWORLD, ClaimOwner.player(OWNER), CLOCK.instant()));

        ClaimResult result = service.trust(OWNER, OVERWORLD, FRIEND, Set.of(
                TrustedPermission.BUILD, TrustedPermission.CONTAINERS, TrustedPermission.USE)).join();

        assertTrue(result.ok());
        assertEquals(Set.of(TrustedPermission.BUILD, TrustedPermission.CONTAINERS, TrustedPermission.USE),
                cache.get(OVERWORLD).orElseThrow().trustedPermissions(FRIEND));
    }

    @Test
    void trustScopesAreIndependentAndMergeWithoutDroppingTheOthers() {
        seed(Claim.created(OVERWORLD, ClaimOwner.player(OWNER), CLOCK.instant()));

        assertTrue(service.trust(OWNER, OVERWORLD, FRIEND, Set.of(TrustedPermission.BUILD)).join().ok());
        assertTrue(service.trust(OWNER, OVERWORLD, FRIEND, Set.of(TrustedPermission.USE)).join().ok());

        assertEquals(Set.of(TrustedPermission.BUILD, TrustedPermission.USE),
                cache.get(OVERWORLD).orElseThrow().trustedPermissions(FRIEND));

        ClaimResult duplicate = service.trust(OWNER, OVERWORLD, FRIEND, Set.of(TrustedPermission.BUILD)).join();
        assertEquals(Messages.CLAIM_TRUST_ALREADY, duplicate.messageKey());
    }

    @Test
    void untrustingOneScopeKeepsTheOthersAndTheLastScopeRemovesTheEntry() {
        seed(Claim.created(OVERWORLD, ClaimOwner.player(OWNER), CLOCK.instant())
                .withTrust(FRIEND, Set.of(TrustedPermission.BUILD, TrustedPermission.CONTAINERS)));

        assertTrue(service.untrust(OWNER, OVERWORLD, FRIEND, Set.of(TrustedPermission.BUILD)).join().ok());
        assertEquals(Set.of(TrustedPermission.CONTAINERS),
                cache.get(OVERWORLD).orElseThrow().trustedPermissions(FRIEND));

        assertTrue(service.untrust(OWNER, OVERWORLD, FRIEND, Set.of(TrustedPermission.CONTAINERS)).join().ok());
        assertTrue(cache.get(OVERWORLD).orElseThrow().trusted().isEmpty(),
                "a player with no scopes left is removed instead of kept as an empty entry");

        assertEquals(Messages.CLAIM_TRUST_NOT_FOUND,
                service.untrust(OWNER, OVERWORLD, FRIEND, Set.of(TrustedPermission.USE)).join().messageKey());
    }

    @Test
    void untrustingAScopeThePlayerDoesNotHaveChangesNothing() {
        seed(Claim.created(OVERWORLD, ClaimOwner.player(OWNER), CLOCK.instant())
                .withTrust(FRIEND, Set.of(TrustedPermission.BUILD)));

        ClaimResult result = service.untrust(OWNER, OVERWORLD, FRIEND, Set.of(TrustedPermission.USE)).join();

        assertEquals(Messages.CLAIM_TRUST_NOT_FOUND, result.messageKey());
        assertEquals(Set.of(TrustedPermission.BUILD),
                cache.get(OVERWORLD).orElseThrow().trustedPermissions(FRIEND));
        assertFalse(repository.log().contains("update:" + OVERWORLD), "no write may be attempted");
    }

    @Test
    void aSuspendedClaimRefusesTrustAndUntrustWhileAnUnsuspendedOneStillTakesThem() {
        seed(Claim.created(OVERWORLD, ClaimOwner.player(OWNER), CLOCK.instant())
                        .withTrust(FRIEND, Set.of(TrustedPermission.BUILD)),
                Claim.created(OVERWORLD_FAR, ClaimOwner.player(OWNER), CLOCK.instant()));
        ClaimService guarded = new ClaimService(store, CLOCK, key -> key.equals(OVERWORLD),
                key -> OptionalLong.empty());

        ClaimResult trust = guarded.trust(OWNER, OVERWORLD, OTHER, Set.of(TrustedPermission.USE)).join();
        assertEquals(Messages.CLAIM_SUSPENDED, trust.messageKey());
        assertEquals(Set.of(), cache.get(OVERWORLD).orElseThrow().trustedPermissions(OTHER));
        assertFalse(repository.log().contains("update:" + OVERWORLD),
                "a suspended claim must not be written");

        ClaimResult untrust = guarded.untrust(OWNER, OVERWORLD, FRIEND).join();
        assertEquals(Messages.CLAIM_SUSPENDED, untrust.messageKey());
        assertEquals(Set.of(TrustedPermission.BUILD),
                cache.get(OVERWORLD).orElseThrow().trustedPermissions(FRIEND),
                "the suspended claim's trust list must be untouched");

        assertTrue(guarded.trust(OWNER, OVERWORLD_FAR, OTHER, Set.of(TrustedPermission.USE)).join().ok(),
                "a claim that is not suspended still takes trust changes");
        assertTrue(guarded.untrust(OWNER, OVERWORLD_FAR, OTHER).join().ok());
    }

    // -------------------------------------------------------------------------------------------------------
    // Concurrency: per-key exclusion and per-owner reservation
    // -------------------------------------------------------------------------------------------------------

    @Test
    void concurrentTrustUpdatesBothSurviveBecauseOneKeyMutatesAtATime() throws Exception {
        seed(Claim.created(OVERWORLD, ClaimOwner.player(OWNER), CLOCK.instant()));
        UUID second = UUID.fromString("bbbbbbbb-cccc-dddd-eeee-ffffffffffff");
        repository.holdUpdates = true;

        CompletableFuture<ClaimResult> first = service.trust(OWNER, OVERWORLD, FRIEND,
                Set.of(TrustedPermission.BUILD));
        CompletableFuture<ClaimResult> concurrent = service.trust(OWNER, OVERWORLD, second,
                Set.of(TrustedPermission.CONTAINERS));

        repository.awaitPendingUpdate();
        assertFalse(concurrent.isDone(), "the second update must wait for the first to finish");
        assertEquals(1, countUpdates(), "a second write for the same key must not start before the first completed");

        repository.releaseUpdates();
        assertTrue(first.join().ok());
        assertTrue(concurrent.join().ok());

        Claim stored = cache.get(OVERWORLD).orElseThrow();
        assertEquals(Set.of(TrustedPermission.BUILD), stored.trustedPermissions(FRIEND),
                "the first grant must survive the second update");
        assertEquals(Set.of(TrustedPermission.CONTAINERS), stored.trustedPermissions(second));
    }

    @Test
    void concurrentCreatesForOneOwnerCommitOneClaimPerKeyAndNeverDuplicate() throws Exception {
        loadEmpty();
        repository.holdCreates = true;
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<CompletableFuture<ClaimResult>> results = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                ClaimKey key = i % 2 == 0 ? NETHER : OVERWORLD;
                results.add(CompletableFuture.supplyAsync(() -> {
                    awaitQuietly(start);
                    return service.claimPlayer(OWNER, key).join();
                }, pool));
            }
            start.countDown();
            repository.releaseCreates();
            pool.shutdown();
            assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));

            long succeeded = results.stream().filter(future -> future.join().ok()).count();
            assertEquals(1, succeeded,
                    "one create in flight per player: the rest are refused rather than racing the allowance");

            long owned = cache.snapshot().stream()
                    .filter(claim -> claim.owner() instanceof ClaimOwner.Player player
                            && player.uuid().equals(OWNER))
                    .count();
            assertEquals(1, owned, "the cache holds exactly one committed claim, never a duplicate");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void aFailedCreateReleasesTheOwnerReservation() {
        loadEmpty();
        repository.nextCreateFailure = StorageFailure.FAILURE;
        assertFalse(service.claimPlayer(OWNER, OVERWORLD).join().ok());

        repository.nextCreateFailure = null;
        ClaimResult retried = service.claimPlayer(OWNER, NETHER).join();

        assertTrue(retried.ok(), "a failure must release the reservation so the player can try again");
    }

    @Test
    void aFailedCreateReleasesTheKeyGateSoTheNextRequestIsNotStuck() {
        loadEmpty();
        repository.nextCreateFailure = StorageFailure.FAILURE;
        service.claimPlayer(OWNER, OVERWORLD).join();

        assertTrue(service.claimPlayer(OTHER, OVERWORLD).join().ok(),
                "the next player must not be blocked behind the failed request");
    }

    private void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /** Runs the production initial load so a cache miss means "unclaimed" rather than "not loaded yet". */
    private void loadEmpty() {
        assertTrue(store.load().join().ok());
        assertTrue(store.ready());
    }

    /** How many writes the fake repository has started, so a held write is visible. */
    private long countUpdates() {
        return repository.log().stream().filter(entry -> entry.startsWith("update:")).count();
    }

    /** Starts the service with durable claims already stored, the way a restarted server finds them. */
    private void seed(Claim... claims) {
        for (Claim claim : claims) {
            repository.stored.put(claim.key(), claim);
        }
        loadEmpty();
    }

    /** A repository whose outcomes the test controls, and which can hold writes open to expose ordering. */
    private static final class FakeRepository implements ClaimRepository {
        private final Map<ClaimKey, Claim> stored = new LinkedHashMap<>();
        private final List<String> calls = new ArrayList<>();
        private int updateCount;
        private StorageFailure nextCreateFailure;
        private StorageFailure nextUpdateFailure;
        private volatile boolean holdUpdates;
        private volatile boolean holdCreates;
        private final CountDownLatch updateLatch = new CountDownLatch(1);
        private final CountDownLatch createLatch = new CountDownLatch(1);
        private volatile CountDownLatch firstUpdateStarted;

        List<String> log() {
            synchronized (calls) {
                return List.copyOf(calls);
            }
        }

        void awaitPendingUpdate() throws InterruptedException {
            CountDownLatch started = firstUpdateStarted;
            assertNotNull(started, "an update should have started");
            assertTrue(started.await(5, TimeUnit.SECONDS), "the held update should reach the repository");
        }

        void releaseUpdates() {
            holdUpdates = false;
            updateLatch.countDown();
        }

        void releaseCreates() {
            holdCreates = false;
            createLatch.countDown();
        }

        @Override
        public CompletableFuture<StorageResult<Claim>> find(ClaimKey key) {
            Claim claim = stored.get(key);
            return CompletableFuture.completedFuture(claim == null
                    ? StorageResult.failure(StorageFailure.NOT_FOUND, "missing")
                    : StorageResult.success(claim));
        }

        @Override
        public CompletableFuture<StorageResult<ClaimSnapshot>> loadAll() {
            synchronized (calls) {
                calls.add("load:ready");
                return CompletableFuture.completedFuture(
                        StorageResult.success(new ClaimSnapshot(List.copyOf(stored.values()), List.of())));
            }
        }

        @Override
        public CompletableFuture<StorageResult<Void>> create(Claim claim) {
            synchronized (calls) {
                calls.add("create:" + claim.key());
            }
            StorageFailure failure = nextCreateFailure;
            nextCreateFailure = null;
            CompletableFuture<StorageResult<Void>> result;
            if (failure != null) {
                result = CompletableFuture.completedFuture(StorageResult.failure(failure, "refused"));
            } else if (holdCreates) {
                result = CompletableFuture.supplyAsync(() -> {
                    await(createLatch);
                    synchronized (stored) {
                        stored.put(claim.key(), claim);
                    }
                    return StorageResult.done();
                });
            } else {
                synchronized (stored) {
                    stored.put(claim.key(), claim);
                }
                result = CompletableFuture.completedFuture(StorageResult.done());
            }
            return result;
        }

        @Override
        public CompletableFuture<StorageResult<Void>> update(Claim claim) {
            int index;
            synchronized (calls) {
                updateCount++;
                index = updateCount;
                calls.add("update:" + claim.key() + (holdUpdates ? "" : ":" + index));
            }
            StorageFailure failure = nextUpdateFailure;
            nextUpdateFailure = null;
            if (failure != null) {
                return CompletableFuture.completedFuture(StorageResult.failure(failure, "refused"));
            }
            if (!holdUpdates) {
                synchronized (stored) {
                    stored.put(claim.key(), claim);
                }
                return CompletableFuture.completedFuture(StorageResult.done());
            }
            if (index == 1) {
                firstUpdateStarted = new CountDownLatch(1);
                firstUpdateStarted.countDown();
            }
            return CompletableFuture.supplyAsync(() -> {
                await(updateLatch);
                synchronized (stored) {
                    stored.put(claim.key(), claim);
                }
                return StorageResult.done();
            });
        }

        @Override
        public CompletableFuture<StorageResult<Void>> delete(ClaimKey key) {
            synchronized (calls) {
                calls.add("delete:" + key);
            }
            synchronized (stored) {
                if (stored.remove(key) == null) {
                    return CompletableFuture.completedFuture(
                            StorageResult.failure(StorageFailure.NOT_FOUND, "missing"));
                }
            }
            return CompletableFuture.completedFuture(StorageResult.done());
        }

        @Override
        public void close() {
        }

        private static void await(CountDownLatch latch) {
            try {
                latch.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
