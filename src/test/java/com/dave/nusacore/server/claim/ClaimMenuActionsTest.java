package com.dave.nusacore.server.claim;

import com.dave.nusacore.core.cache.ClaimCache;
import com.dave.nusacore.core.claim.*;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.core.storage.ClaimRepository;
import com.dave.nusacore.core.storage.StorageFailure;
import com.dave.nusacore.core.storage.StorageResult;
import com.dave.nusacore.network.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.RejectedExecutionException;

import static org.junit.jupiter.api.Assertions.*;

/** Actual receiver handler, service and commit/cache path; only the game and durable repository boundaries are faked. */
class ClaimMenuActionsTest {
    private static final UUID OWNER = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private static final UUID FRIEND = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");
    private static final ClaimKey KEY = ClaimKey.fromChunk("minecraft:overworld", -4, 8);
    private static final Instant CREATED = Instant.parse("2026-01-02T03:04:05Z");
    private final Queue<Runnable> serverTasks = new ConcurrentLinkedQueue<>();
    private final Thread serverThread = Thread.currentThread();
    private final Repository repository = new Repository();
    private final ClaimCache cache = new ClaimCache();
    private final ClaimStore store = new ClaimStore(repository, cache, serverTasks::add);
    private final ClaimService service = new ClaimService(store, Clock.fixed(CREATED, ZoneOffset.UTC));
    private ClaimService liveService = service;
    private final ClaimMenuActions handler = new ClaimMenuActions(() -> liveService);
    private final Player player = new Player();
    private long tick;
    private long requestId;

    @Test void defaultsDenyAndBypassDoesNotGrantClaimManagement() {
        seed();
        assertFalse(handler.open(player));
        grant(PermissionNodes.MENU_OPEN, PermissionNodes.CLAIM_BYPASS);
        assertTrue(handler.open(player));
        assertTrue(snapshot().view().allowedActions().isEmpty());
        send(MenuAction.CLAIM, "", 0);
        assertEquals(Messages.NO_PERMISSION, result().messageKey());
        assertEquals(0, repository.writes);
    }

    @Test void ownerNeedsEachNodeAndTrustedPlayersHaveAccessNotManagement() {
        seed(own().withTrust(FRIEND, Set.of(TrustedPermission.BUILD)));
        grant(PermissionNodes.MENU_OPEN, PermissionNodes.CLAIM_UNCLAIM);
        handler.open(player);
        assertEquals(Set.of(MenuAction.UNCLAIM), snapshot().view().allowedActions());
        send(MenuAction.TRUST, "River", 7);
        assertEquals(0, player.lookups);
        assertEquals(Messages.NO_PERMISSION, result().messageKey());

        grant(PermissionNodes.MENU_OPEN, PermissionNodes.CLAIM_UNCLAIM, PermissionNodes.CLAIM_TRUST);
        handler.refresh(player);
        assertEquals(Set.of(MenuAction.UNCLAIM, MenuAction.TRUST, MenuAction.UNTRUST), snapshot().view().allowedActions());
        assertEquals(FRIEND, snapshot().view().trusted().getFirst().playerId());

        player.id = FRIEND;
        handler.open(player);
        assertEquals(ClaimMenuView.Status.OTHER, snapshot().view().status());
        assertEquals(Set.of(TrustedPermission.BUILD), snapshot().view().viewerScopes());
        assertTrue(snapshot().view().trusted().isEmpty());
        assertTrue(snapshot().view().allowedActions().isEmpty());
        assertFalse(snapshot().view().canManage());
        send(MenuAction.UNCLAIM, "", 0);
        assertEquals(Messages.NO_PERMISSION, result().messageKey());
        assertEquals(0, repository.writes);
    }

    @Test void adminLandIsNotACredentialAndAdminNodeOnlyAddsTheExistingRemoveOperation() {
        seed(Claim.created(KEY, ClaimOwner.ADMIN, CREATED).withTrust(FRIEND, Set.of(TrustedPermission.USE)));
        grant(PermissionNodes.MENU_OPEN, PermissionNodes.CLAIM_TRUST, PermissionNodes.CLAIM_UNCLAIM,
                PermissionNodes.CLAIM_BYPASS);
        handler.open(player);
        assertEquals(ClaimMenuView.Status.ADMIN, snapshot().view().status());
        assertFalse(snapshot().view().canManage());
        assertTrue(snapshot().view().trusted().isEmpty());
        assertTrue(snapshot().view().allowedActions().isEmpty());
        send(MenuAction.REMOVE_ADMIN, "", 0);
        assertEquals(0, repository.writes);

        grant(PermissionNodes.MENU_OPEN, PermissionNodes.CLAIM_ADMIN, PermissionNodes.CLAIM_TRUST);
        handler.refresh(player);
        assertEquals(Set.of(MenuAction.REMOVE_ADMIN), snapshot().view().allowedActions());
        assertTrue(snapshot().view().canReadTrusted());
        assertEquals(FRIEND, snapshot().view().trusted().getFirst().playerId());
        send(MenuAction.TRUST, FRIEND.toString(), 7);
        assertEquals(0, repository.writes, "the service cannot grant trust on administrator land");
        send(MenuAction.REMOVE_ADMIN, "", 0);
        assertTrue(result().success());
        assertEquals(Messages.CLAIM_ADMIN_REMOVED, result().messageKey());
        assertTrue(cache.get(KEY).isEmpty());
    }

    @Test void adminRemoveHasTheSameAnyClaimScopeAsTheExistingService() {
        seed(own());
        player.id = FRIEND;
        grant(PermissionNodes.MENU_OPEN, PermissionNodes.CLAIM_ADMIN);
        handler.open(player);
        assertEquals(Set.of(MenuAction.REMOVE_ADMIN), snapshot().view().allowedActions());
        send(MenuAction.REMOVE_ADMIN, "", 0);
        assertTrue(result().success());
        assertTrue(repository.stored.isEmpty());
    }

    @Test void claimAcknowledgesOnlyAfterCommitAndServerActivationThenRefreshesImmediately() {
        seed();
        grant(PermissionNodes.MENU_OPEN, PermissionNodes.CLAIM_CREATE);
        handler.open(player);
        ClaimMenuPayload before = snapshot();
        repository.nextCommit = new CompletableFuture<>();
        send(MenuAction.CLAIM, "", 0);
        assertTrue(results().isEmpty());
        assertTrue(cache.get(KEY).isEmpty());
        assertTrue(repository.stored.isEmpty());

        CompletableFuture.runAsync(() -> repository.nextCommit.complete(StorageResult.done())).join();
        assertTrue(results().isEmpty(), "a worker cannot send game packets");
        assertTrue(cache.get(KEY).isEmpty(), "activation is queued on the server thread");
        drain();
        assertTrue(result().success());
        assertEquals(Messages.CLAIM_CREATED_FREE, result().messageKey());
        assertEquals(ClaimOwner.player(OWNER), repository.stored.get(KEY).owner());
        assertEquals(ClaimMenuView.Status.OWN, snapshot().view().status());
        assertEquals(before.revision() + 1, snapshot().revision());
        assertFalse(snapshot().open());
        assertInstanceOf(ClaimMenuPayload.class, player.sent.getLast());
    }

    @Test void globalAllowanceIsNotResetByChangingDimensionAndUnclaimReleasesIt() {
        seed(own());
        grant(PermissionNodes.MENU_OPEN, PermissionNodes.CLAIM_CREATE, PermissionNodes.CLAIM_UNCLAIM);
        player.key = ClaimKey.fromChunk("minecraft:the_nether", -4, 8);
        handler.open(player);
        assertEquals(1, snapshot().view().ownedClaimCount());
        assertFalse(snapshot().view().allowedActions().contains(MenuAction.CLAIM));
        send(MenuAction.CLAIM, "", 0);
        assertEquals(0, repository.writes);
        player.key = KEY;
        handler.refresh(player);
        send(MenuAction.UNCLAIM, "", 0);
        assertTrue(result().success());
        assertEquals(Set.of(MenuAction.CLAIM), snapshot().view().allowedActions());
        assertEquals(0, snapshot().view().ownedClaimCount());
    }

    @Test void releaseIsRefusedWhileTheClaimHasArrears() {
        seed(own());
        grant(PermissionNodes.MENU_OPEN, PermissionNodes.CLAIM_UNCLAIM);
        liveService = new ClaimService(store, Clock.fixed(CREATED, ZoneOffset.UTC), key -> true,
                key -> OptionalLong.of(750));
        handler.open(player);

        assertEquals(Set.of(MenuAction.UNCLAIM), snapshot().view().allowedActions());
        send(MenuAction.UNCLAIM, "", 0);

        assertFalse(result().success());
        assertEquals(Messages.CLAIM_UNCLAIM_ARREARS, result().messageKey());
        assertEquals(List.of("750"), result().arguments());
        assertEquals(0, repository.writes, "a refused release must not reach storage");
        assertNotNull(cache.get(KEY).orElseThrow());
    }

    @Test void trustAndUuidUntrustUseServiceScopesWithoutNameLookupForRemoval() {
        seed(own());
        grant(PermissionNodes.MENU_OPEN, PermissionNodes.CLAIM_TRUST);
        handler.open(player);
        send(MenuAction.TRUST, FRIEND.toString(), 5);
        assertEquals(Set.of(TrustedPermission.BUILD, TrustedPermission.USE), cache.get(KEY).orElseThrow().trustedPermissions(FRIEND));
        assertEquals(Messages.CLAIM_TRUST_ADDED, result().messageKey());
        assertEquals(FRIEND, snapshot().view().trusted().getFirst().playerId());
        assertTrue(snapshot().view().trusted().getFirst().name().endsWith("…"));
        send(MenuAction.UNTRUST, FRIEND.toString(), 1);
        assertEquals(Set.of(TrustedPermission.USE), cache.get(KEY).orElseThrow().trustedPermissions(FRIEND));
        send(MenuAction.UNTRUST, FRIEND.toString(), 0);
        assertEquals(Messages.CLAIM_TRUST_REMOVED, result().messageKey());
        assertTrue(cache.get(KEY).orElseThrow().trusted().isEmpty());
        assertEquals(0, player.lookups);
    }

    @Test void staleRevisionMenuDimensionOrChunkCannotMutate() {
        seed();
        grant(PermissionNodes.MENU_OPEN, PermissionNodes.CLAIM_CREATE);
        handler.open(player);
        ClaimMenuPayload current = snapshot();
        List<MenuActionRequest> stale = List.of(
                new MenuActionRequest(1, current.menuId() + 1, current.revision(), 1, KEY.dimension(), -4, 8, MenuAction.CLAIM, "", 0),
                new MenuActionRequest(1, current.menuId(), current.revision() + 1, 2, KEY.dimension(), -4, 8, MenuAction.CLAIM, "", 0),
                new MenuActionRequest(1, current.menuId(), current.revision(), 3, "minecraft:the_nether", -4, 8, MenuAction.CLAIM, "", 0),
                new MenuActionRequest(1, current.menuId(), current.revision(), 4, KEY.dimension(), -5, 8, MenuAction.CLAIM, "", 0));
        for (MenuActionRequest request : stale) {
            handler.receive(player, request, tick += 10);
            assertEquals(MenuActionResultPayload.STALE_MENU, result().messageKey());
        }
        assertEquals(0, repository.writes);
    }

    @Test void movingOrCommittedClaimChangesInvalidateSnapshotBeforeTheNextPeriodicTick() {
        seed(own());
        grant(PermissionNodes.MENU_OPEN, PermissionNodes.CLAIM_UNCLAIM);
        handler.open(player);
        MenuActionRequest request = request(MenuAction.UNCLAIM, "", 0);
        cache.activateAfterCommit(own().withTrust(FRIEND, Set.of(TrustedPermission.USE)));
        handler.receive(player, request, tick += 10);
        assertEquals(MenuActionResultPayload.STALE_MENU, result().messageKey());
        assertTrue(snapshot().revision() > request.revision());
        request = request(MenuAction.UNCLAIM, "", 0);
        player.key = ClaimKey.fromChunk(KEY.dimension(), 30, 8);
        handler.receive(player, request, tick += 10);
        assertEquals(MenuActionResultPayload.STALE_MENU, result().messageKey());
        assertEquals(30, snapshot().chunkX());
        assertEquals(0, repository.writes);
    }

    @Test void closedReplacedDisconnectedAndStoppedSessionsRejectActions() {
        seed();
        grant(PermissionNodes.MENU_OPEN, PermissionNodes.CLAIM_CREATE);
        handler.open(player);
        MenuActionRequest request = request(MenuAction.CLAIM, "", 0);
        handler.close(player, request.menuId());
        handler.receive(player, request, tick += 10);
        assertEquals(0, repository.writes);
        handler.open(player);
        request = request(MenuAction.CLAIM, "", 0);
        player.connection = new Object();
        handler.receive(player, request, tick += 10);
        assertEquals(0, repository.writes);
        handler.open(player);
        request = request(MenuAction.CLAIM, "", 0);
        player.connected = false;
        handler.disconnect(player.id);
        handler.receive(player, request, tick += 10);
        assertEquals(0, repository.writes);
        player.connected = true;
        handler.open(player);
        request = request(MenuAction.CLAIM, "", 0);
        handler.stop();
        handler.receive(player, request, tick += 10);
        assertEquals(0, repository.writes);
        assertFalse(handler.open(player));
    }

    @Test void malformedTargetsScopesAndProtocolNeverReachLookupOrStorage() {
        seed(own());
        grant(PermissionNodes.MENU_OPEN, PermissionNodes.CLAIM_TRUST, PermissionNodes.CLAIM_UNCLAIM);
        handler.open(player);
        for (MenuActionRequest request : List.of(
                request(MenuAction.TRUST, "bad name", 7), request(MenuAction.TRUST, "River", 0),
                request(MenuAction.TRUST, "River", 8), request(MenuAction.UNTRUST, "River", 0),
                request(MenuAction.UNTRUST, FRIEND.toString(), -1), request(MenuAction.UNCLAIM, "", 7),
                request(null, "", 0))) {
            handler.receive(player, request, tick += 10);
            assertEquals(MenuActionResultPayload.INVALID_REQUEST, result().messageKey());
        }
        var current = snapshot();
        handler.receive(player, new MenuActionRequest(999, current.menuId(), current.revision(), ++requestId,
                KEY.dimension(), KEY.chunkX(), KEY.chunkZ(), MenuAction.TRUST, "River", 7), tick += 10);
        assertEquals(MenuActionResultPayload.INVALID_REQUEST, result().messageKey());
        assertEquals(0, player.lookups);
        assertEquals(0, repository.writes);
    }

    @Test void duplicatePendingAndFloodRequestsAreBoundedAcrossMenuReopens() {
        seed(own());
        grant(PermissionNodes.MENU_OPEN, PermissionNodes.CLAIM_TRUST);
        handler.open(player);
        MenuActionRequest original = request(MenuAction.TRUST, "River", 7);
        handler.receive(player, original, tick);
        handler.receive(player, original, tick + 1);
        assertTrue(results().isEmpty(), "a replay cannot race a rejection against the original result");
        for (int i = 0; i < 100; i++) handler.receive(player, request(MenuAction.TRUST, "River", 7), tick + 1);
        assertEquals(1, results().size(), "at most one rate-limit response per window");
        assertEquals(MenuActionResultPayload.RATE_LIMITED, result().messageKey());
        handler.receive(player, request(MenuAction.TRUST, "River", 7), tick += 10);
        assertEquals(MenuActionResultPayload.PENDING, result().messageKey());
        handler.close(player, original.menuId());
        handler.open(player);
        send(MenuAction.TRUST, "River", 7);
        assertEquals(MenuActionResultPayload.PENDING, result().messageKey());
        assertEquals(1, player.lookups);
        assertEquals(0, repository.writes);
        player.lookup.complete(Optional.of(FRIEND));
        drain();
        assertEquals(0, repository.writes, "a lookup for a closed/replaced menu cannot write");
    }

    @Test void outOfOrderRequestCannotReplayAfterARateLimitedAttempt() {
        seed(own());
        grant(PermissionNodes.MENU_OPEN, PermissionNodes.CLAIM_TRUST);
        handler.open(player);
        handler.receive(player, request(MenuAction.TRUST, "bad name", 7), 0);
        var refused = request(MenuAction.TRUST, FRIEND.toString(), 7);
        handler.receive(player, refused, 1);
        handler.receive(player, refused, 20);
        assertEquals(0, repository.writes);
    }

    @Test void identityLookupResumesOnServerThreadAndRechecksPermissions() {
        seed(own());
        grant(PermissionNodes.MENU_OPEN, PermissionNodes.CLAIM_TRUST);
        handler.open(player);
        send(MenuAction.TRUST, "River", 7);
        grant(PermissionNodes.MENU_OPEN);
        CompletableFuture.runAsync(() -> player.lookup.complete(Optional.of(FRIEND))).join();
        assertTrue(results().isEmpty());
        drain();
        assertEquals(0, repository.writes);
        assertFalse(result().success());
        assertTrue(snapshot().view().allowedActions().isEmpty());
    }

    @Test void revokedMenuPermissionSendsUnknownSnapshotAndClearsSubscriptionDuringLookup() {
        seed(own());
        grant(PermissionNodes.MENU_OPEN, PermissionNodes.CLAIM_TRUST);
        handler.open(player);
        send(MenuAction.TRUST, "River", 7);
        grant();
        CompletableFuture.runAsync(() -> player.lookup.complete(Optional.of(FRIEND))).join();
        drain();
        assertEquals(0, repository.writes);
        assertEquals(ClaimMenuView.Status.UNKNOWN, snapshot().view().status());
        assertEquals(Messages.NO_PERMISSION, snapshot().view().readinessReason());
        assertTrue(snapshot().view().trusted().isEmpty());
        assertTrue(snapshot().view().allowedActions().isEmpty());
        assertTrue(handler.subscribers().isEmpty());
    }

    @Test void periodicPermissionRevocationClearsPreviouslyVisibleTrustAndCapabilities() {
        seed(own().withTrust(FRIEND, Set.of(TrustedPermission.USE)));
        grant(PermissionNodes.MENU_OPEN, PermissionNodes.CLAIM_TRUST);
        handler.open(player);
        assertFalse(snapshot().view().trusted().isEmpty());
        grant();
        handler.refresh(player);
        assertEquals(Messages.NO_PERMISSION, snapshot().view().readinessReason());
        assertTrue(snapshot().view().trusted().isEmpty());
        assertTrue(snapshot().view().allowedActions().isEmpty());
        assertFalse(snapshot().view().canManage());
        assertTrue(handler.subscribers().isEmpty());
    }

    @Test void aLateCloseForThePreviousMenuCannotCloseItsReplacement() {
        seed();
        grant(PermissionNodes.MENU_OPEN, PermissionNodes.CLAIM_CREATE);
        handler.open(player);
        long old = snapshot().menuId();
        handler.open(player);
        handler.close(player, old);
        send(MenuAction.CLAIM, "", 0);
        assertTrue(result().success());
    }

    @Test void stoppedServerNeverFallsBackToGameAccessOnTheLookupWorker() {
        seed(own());
        grant(PermissionNodes.MENU_OPEN, PermissionNodes.CLAIM_TRUST);
        handler.open(player);
        send(MenuAction.TRUST, "River", 7);
        handler.stop();
        player.rejectExecutor = true;
        CompletableFuture.runAsync(() -> player.lookup.complete(Optional.of(FRIEND))).join();
        assertEquals(0, repository.writes);
        assertTrue(results().isEmpty());
        assertTrue(serverTasks.isEmpty());
    }

    @Test void movementDisconnectShutdownAndStorageReplacementDuringLookupCannotWrite() {
        for (String invalidation : List.of("movement", "disconnect", "stop", "storage")) {
            handler.start();
            player.connected = true;
            player.key = KEY;
            liveService = service;
            seed(own());
            grant(PermissionNodes.MENU_OPEN, PermissionNodes.CLAIM_TRUST);
            player.lookup = new CompletableFuture<>();
            handler.open(player);
            send(MenuAction.TRUST, "River", 7);
            switch (invalidation) {
                case "movement" -> player.key = ClaimKey.fromChunk(KEY.dimension(), 22, 8);
                case "disconnect" -> { player.connected = false; handler.disconnect(player.id); }
                case "stop" -> handler.stop();
                case "storage" -> liveService = null;
            }
            CompletableFuture.runAsync(() -> player.lookup.complete(Optional.of(FRIEND))).join();
            drain();
            assertEquals(0, repository.writes, invalidation);
        }
    }

    @Test void unknownAndExceptionalLookupFailWithoutWriting() {
        seed(own());
        grant(PermissionNodes.MENU_OPEN, PermissionNodes.CLAIM_TRUST);
        handler.open(player);
        send(MenuAction.TRUST, "River", 7);
        player.lookup.complete(Optional.empty());
        drain();
        assertEquals(Messages.CLAIM_PLAYER_NOT_FOUND, result().messageKey());
        assertEquals(List.of("River"), result().arguments());
        player.lookup = new CompletableFuture<>();
        send(MenuAction.TRUST, "River", 7);
        CompletableFuture.runAsync(() -> player.lookup.completeExceptionally(new IllegalStateException("lookup failed"))).join();
        drain();
        assertEquals(Messages.CLAIM_PLAYER_NOT_FOUND, result().messageKey());
        assertEquals(0, repository.writes);
    }

    @Test void successfulNameLookupUsesResolvedUuidOnServerThread() {
        seed(own());
        grant(PermissionNodes.MENU_OPEN, PermissionNodes.CLAIM_TRUST);
        handler.open(player);
        send(MenuAction.TRUST, "River", 3);
        CompletableFuture.runAsync(() -> player.lookup.complete(Optional.of(FRIEND))).join();
        assertEquals(0, repository.writes);
        drain();
        assertTrue(result().success());
        assertEquals(Set.of(TrustedPermission.BUILD, TrustedPermission.CONTAINERS), cache.get(KEY).orElseThrow().trustedPermissions(FRIEND));
    }

    @Test void failedAsyncCommitNeverReportsSuccessOrChangesCacheAndCanBeRetried() {
        seed(own());
        grant(PermissionNodes.MENU_OPEN, PermissionNodes.CLAIM_UNCLAIM);
        handler.open(player);
        repository.nextCommit = new CompletableFuture<>();
        send(MenuAction.UNCLAIM, "", 0);
        CompletableFuture.runAsync(() -> repository.nextCommit.completeExceptionally(new IllegalStateException("disk failure"))).join();
        assertTrue(results().isEmpty());
        drain();
        assertFalse(result().success());
        assertEquals(Messages.CLAIM_STORAGE_ERROR, result().messageKey());
        assertEquals(own(), cache.get(KEY).orElseThrow());
        assertEquals(ClaimMenuView.Status.OWN, snapshot().view().status());
        repository.nextCommit = null;
        send(MenuAction.UNCLAIM, "", 0);
        assertTrue(result().success());
    }

    @Test void closeAndReopenDuringWriteCannotDuplicateOrDeliverTheOldResultIntoTheNewMenu() {
        seed();
        grant(PermissionNodes.MENU_OPEN, PermissionNodes.CLAIM_CREATE);
        handler.open(player);
        repository.nextCommit = new CompletableFuture<>();
        send(MenuAction.CLAIM, "", 0);
        handler.close(player, snapshot().menuId());
        handler.open(player);
        long currentMenu = snapshot().menuId();
        send(MenuAction.CLAIM, "", 0);
        assertEquals(MenuActionResultPayload.PENDING, result().messageKey());
        assertEquals(1, repository.writes);
        repository.nextCommit.complete(StorageResult.done());
        drain();
        assertEquals(1, results().size());
        assertEquals(currentMenu, snapshot().menuId());
        assertEquals(ClaimMenuView.Status.OWN, snapshot().view().status());
    }

    @Test void loadingUnavailableAndMissingActionChannelAreFailClosed() {
        grant(PermissionNodes.MENU_OPEN, PermissionNodes.CLAIM_CREATE);
        handler.open(player);
        assertEquals(ClaimMenuView.Status.UNKNOWN, snapshot().view().status());
        assertEquals(Messages.CLAIM_READY_LOADING, snapshot().view().readinessReason());
        send(MenuAction.CLAIM, "", 0);
        assertEquals(0, repository.writes);
        store.markUnavailable();
        handler.refresh(player);
        assertEquals(Messages.CLAIM_READY_UNAVAILABLE, snapshot().view().readinessReason());
        liveService = null;
        handler.refresh(player);
        assertTrue(snapshot().view().allowedActions().isEmpty());
    }

    @Test void clientWithoutResultChannelReceivesNoActionCapabilities() {
        seed();
        grant(PermissionNodes.MENU_OPEN, PermissionNodes.CLAIM_CREATE);
        player.supportsActions = false;
        handler.open(player);
        assertTrue(snapshot().view().allowedActions().isEmpty());
        send(MenuAction.CLAIM, "", 0);
        assertEquals(0, repository.writes);
        assertTrue(results().isEmpty());
    }

    private Claim own() { return Claim.created(KEY, ClaimOwner.player(OWNER), CREATED); }

    private void seed(Claim... claims) {
        repository.stored.clear();
        for (Claim claim : claims) repository.stored.put(claim.key(), claim);
        store.load().join();
    }

    private void grant(String... nodes) { player.granted = Set.of(nodes); }

    private MenuActionRequest request(MenuAction action, String target, int mask) {
        ClaimMenuPayload current = snapshot();
        return new MenuActionRequest(1, current.menuId(), current.revision(), ++requestId, current.dimension(),
                current.chunkX(), current.chunkZ(), action, target, mask);
    }

    private void send(MenuAction action, String target, int mask) {
        handler.receive(player, request(action, target, mask), tick += 10);
        drain();
    }

    private void drain() {
        Runnable task;
        while ((task = serverTasks.poll()) != null) task.run();
    }

    private ClaimMenuPayload snapshot() {
        return player.sent.stream().filter(ClaimMenuPayload.class::isInstance).map(ClaimMenuPayload.class::cast).toList().getLast();
    }

    private List<MenuActionResultPayload> results() {
        return player.sent.stream().filter(MenuActionResultPayload.class::isInstance).map(MenuActionResultPayload.class::cast).toList();
    }

    private MenuActionResultPayload result() { return results().getLast(); }

    private final class Player implements ClaimMenuActions.Player {
        UUID id = OWNER;
        Object connection = new Object();
        boolean connected = true;
        boolean supportsActions = true;
        boolean rejectExecutor;
        ClaimKey key = KEY;
        Set<String> granted = Set.of();
        List<CustomPacketPayload> sent = new ArrayList<>();
        CompletableFuture<Optional<UUID>> lookup = new CompletableFuture<>();
        int lookups;

        private void gameThread() { assertSame(serverThread, Thread.currentThread(), "game access on a worker"); }
        @Override public UUID id() { gameThread(); return id; }
        @Override public Object connection() { gameThread(); return connection; }
        @Override public boolean connected() { gameThread(); return connected; }
        @Override public boolean supportsActions() { gameThread(); return supportsActions; }
        @Override public ClaimKey key() { gameThread(); return key; }
        @Override public boolean permits(String node) { gameThread(); return granted.contains(node); }
        @Override public void send(CustomPacketPayload payload) { gameThread(); sent.add(payload); }
        @Override public CompletableFuture<Optional<UUID>> resolve(String input) { gameThread(); lookups++; return lookup; }
        @Override public void execute(Runnable task) {
            if (rejectExecutor) throw new RejectedExecutionException("server stopped");
            serverTasks.add(task);
        }
        @Override public String nameOf(UUID id) { gameThread(); return id.toString(); }
        @Override public boolean isOnline(UUID id) { gameThread(); return false; }
    }

    private final class Repository implements ClaimRepository {
        Map<ClaimKey, Claim> stored = new HashMap<>();
        CompletableFuture<StorageResult<Void>> nextCommit;
        int writes;

        @Override public CompletableFuture<StorageResult<Claim>> find(ClaimKey key) {
            return CompletableFuture.completedFuture(stored.containsKey(key) ? StorageResult.success(stored.get(key))
                    : StorageResult.failure(StorageFailure.NOT_FOUND, "missing"));
        }
        @Override public CompletableFuture<StorageResult<ClaimSnapshot>> loadAll() {
            return CompletableFuture.completedFuture(StorageResult.success(new ClaimSnapshot(List.copyOf(stored.values()), List.of())));
        }
        private CompletableFuture<StorageResult<Void>> write(Runnable commit) {
            assertSame(serverThread, Thread.currentThread(), "service mutation must start on the server thread");
            writes++;
            CompletableFuture<StorageResult<Void>> future = nextCommit == null
                    ? CompletableFuture.completedFuture(StorageResult.done()) : nextCommit;
            return future.thenApply(result -> { if (result.ok()) commit.run(); return result; });
        }
        @Override public CompletableFuture<StorageResult<Void>> create(Claim claim) {
            return write(() -> stored.put(claim.key(), claim));
        }
        @Override public CompletableFuture<StorageResult<Void>> update(Claim claim) {
            return write(() -> stored.put(claim.key(), claim));
        }
        @Override public CompletableFuture<StorageResult<Void>> delete(ClaimKey key) { return write(() -> stored.remove(key)); }
        @Override public void close() { }
    }
}
