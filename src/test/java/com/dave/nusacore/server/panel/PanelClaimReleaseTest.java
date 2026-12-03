package com.dave.nusacore.server.panel;

import com.dave.nusacore.core.cache.ClaimCache;
import com.dave.nusacore.core.claim.Claim;
import com.dave.nusacore.core.claim.ClaimKey;
import com.dave.nusacore.core.claim.ClaimOwner;
import com.dave.nusacore.core.claim.ClaimService;
import com.dave.nusacore.core.claim.ClaimStore;
import com.dave.nusacore.core.message.PanelText;
import com.dave.nusacore.core.panel.PanelAction;
import com.dave.nusacore.core.panel.PanelPage;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.core.storage.ClaimRepository;
import com.dave.nusacore.core.storage.StorageFailure;
import com.dave.nusacore.core.storage.StorageResult;
import com.dave.nusacore.network.PanelActionRequest;
import com.dave.nusacore.network.PanelActionResultPayload;
import com.dave.nusacore.network.PanelPayload;
import com.dave.nusacore.network.PanelProtocol;
import com.dave.nusacore.network.PanelRequest;
import com.dave.nusacore.server.claim.PlayerIdentityResolver;
import net.minecraft.SharedConstants;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PanelClaimReleaseTest {
    private static final UUID OWNER = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private static final UUID OTHER = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");
    private static final ClaimKey KEY = new ClaimKey("minecraft:the_nether", -16, 24, -1, 39);
    private static final ClaimKey NEIGHBOR = new ClaimKey(KEY.dimension(), 0, 24, 15, 39);
    private static final String TARGET = "minecraft:the_nether|-16|24|-1|39";

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void theBookAndItsPanelShareAnIdAndAnOldCloseDoesNotCloseTheNewBook() {
        var test = new Fixture(OWNER, 0);
        try (var permission = mockStatic(PermissionNodes.class)) {
            permission.when(() -> PermissionNodes.check(test.player, PermissionNodes.MENU_OPEN)).thenReturn(true);
            test.runtime.request(test.player, page(81, PanelPage.CLAIMS));
            assertTrue(test.packets.isEmpty(), "a page request does not open a book by itself");

            test.runtime.open(OWNER, 81);
            test.runtime.request(test.player, page(81, PanelPage.CLAIMS));
            assertEquals(81, test.snapshot().menuId());

            test.runtime.open(OWNER, 93);
            test.runtime.close(OWNER, 81);
            test.packets.clear();
            test.runtime.request(test.player, page(81, PanelPage.CLAIMS));
            assertTrue(test.packets.isEmpty());

            test.runtime.request(test.player, page(93, PanelPage.CLAIMS));
            assertEquals(93, test.snapshot().menuId());
            long revision = test.snapshot().revision();
            test.runtime.request(test.player, page(93, PanelPage.CLAIMS));
            assertEquals(revision, test.snapshot().revision(), "refreshing the same page does not invalidate clicks");
            test.runtime.request(test.player, page(93, PanelPage.QUEST));
            assertTrue(test.snapshot().revision() > revision);
            test.requestRelease(93, revision, 1, TARGET);
            verifyNoInteractions(test.repository);
        }
    }

    @Test
    void aConfirmedReleaseRefreshesOnlyAfterCommitAndDoesNotDeleteAnotherClaim() {
        var test = new Fixture(OWNER, 0);
        try (var permission = mockStatic(PermissionNodes.class)) {
            permission.when(() -> PermissionNodes.check(test.player, PermissionNodes.MENU_OPEN)).thenReturn(true);
            permission.when(() -> PermissionNodes.check(test.player, PermissionNodes.CLAIM_UNCLAIM)).thenReturn(true);
            test.open();
            test.release(1, TARGET);
            test.release(1, TARGET);

            verify(test.repository).delete(KEY);
            assertTrue(test.packets.isEmpty(), "no reply or new view until the storage result is known");
            assertTrue(test.cache.get(KEY).isPresent());

            test.commit.complete(StorageResult.done());
            assertTrue(test.result().success());
            assertEquals(PanelText.claimKey("released"), test.result().messageKey());
            assertEquals(31, test.result().menuId());
            assertEquals(1, test.result().requestId());
            assertEquals(List.of(NEIGHBOR.minX()), test.snapshot().claims().rows().stream().map(PanelPayload.Claim::minX)
                    .toList());
            assertTrue(test.cache.get(KEY).isEmpty());
            assertTrue(test.cache.get(NEIGHBOR).isPresent());
            verifyNoMoreInteractions(test.repository);
        }
    }

    @Test
    void releaseRefusalsLeaveTheClaimAndNameTheReason() {
        for (var test : List.of(new Fixture(OWNER, 0), new Fixture(OTHER, 0), new Fixture(OWNER, 750))) {
            try (var permission = mockStatic(PermissionNodes.class)) {
                permission.when(() -> PermissionNodes.check(test.player, PermissionNodes.MENU_OPEN)).thenReturn(true);
                boolean denied = test.owner.equals(OWNER) && test.owed == 0;
                permission.when(() -> PermissionNodes.check(test.player, PermissionNodes.CLAIM_UNCLAIM))
                        .thenReturn(!denied);
                test.open();
                test.release(1, TARGET);

                String reason = denied ? "no_permission" : test.owed == 0 ? "not_owner" : "arrears";
                assertEquals(PanelText.claimKey(reason), test.result().messageKey());
                assertFalse(test.result().success());
                if (test.owed > 0) {
                    assertEquals(List.of("750"), test.result().arguments());
                    assertTrue(PanelText.result(test.result().messageKey(), "750").orElseThrow().contains("750 Scrip"));
                }
                assertTrue(test.cache.get(KEY).isPresent());
                verifyNoInteractions(test.repository);
            }
        }
    }

    @Test
    void aStaleRectangleAndAnUncommittedDeleteCannotLookReleased() {
        var test = new Fixture(OWNER, 0);
        try (var permission = mockStatic(PermissionNodes.class)) {
            permission.when(() -> PermissionNodes.check(test.player, PermissionNodes.MENU_OPEN)).thenReturn(true);
            permission.when(() -> PermissionNodes.check(test.player, PermissionNodes.CLAIM_UNCLAIM)).thenReturn(true);
            test.open();
            test.release(1, "minecraft:the_nether|-16|24|-2|39");
            assertEquals(PanelText.claimKey("unknown_claim"), test.result().messageKey());
            verifyNoInteractions(test.repository);

            test.release(2, TARGET);
            test.commit.complete(StorageResult.failure(StorageFailure.FAILURE, "test disk failure"));
            assertFalse(test.result().success());
            assertEquals(PanelText.claimKey("storage_error"), test.result().messageKey());
            assertTrue(test.cache.get(KEY).isPresent());
            assertEquals(2, test.snapshot().claims().rows().size());
        }
    }

    @Test
    void aTimedOutTrustLookupDoesNotKeepReleaseBlocked() {
        var test = new Fixture(OWNER, 0);
        try (var permission = mockStatic(PermissionNodes.class);
             var resolver = mockStatic(PlayerIdentityResolver.class)) {
            permission.when(() -> PermissionNodes.check(test.player, PermissionNodes.MENU_OPEN)).thenReturn(true);
            permission.when(() -> PermissionNodes.check(test.player, PermissionNodes.CLAIM_UNCLAIM)).thenReturn(true);
            permission.when(() -> PermissionNodes.check(test.player, PermissionNodes.CLAIM_TRUST)).thenReturn(true);
            resolver.when(() -> PlayerIdentityResolver.resolve(test.server, "Budi"))
                    .thenReturn(CompletableFuture.failedFuture(new TimeoutException()));
            test.open();
            test.runtime.action(test.player, new PanelActionRequest(PanelProtocol.ACTION_VERSION, 31, test.revision,
                    1, (byte) PanelAction.CLAIM_TRUST.ordinal(), TARGET + "|Budi"));
            assertEquals(PanelText.claimKey("lookup_timeout"), test.result().messageKey());
            verifyNoInteractions(test.repository);

            test.release(2, TARGET);
            test.commit.complete(StorageResult.done());
            assertTrue(test.result().success());
            verify(test.repository).delete(KEY);
        }
    }

    private static PanelRequest page(long book, PanelPage page) {
        return new PanelRequest(PanelProtocol.PROTOCOL_VERSION, book, (byte) page.ordinal());
    }

    private static final class Fixture {
        private final ClaimRepository repository = mock(ClaimRepository.class);
        private final ClaimCache cache = new ClaimCache();
        private final MinecraftServer server = mock(MinecraftServer.class);
        private final ServerPlayer player = mock(ServerPlayer.class);
        private final List<CustomPacketPayload> packets = new ArrayList<>();
        private final CompletableFuture<StorageResult<Void>> commit = new CompletableFuture<>();
        private final PanelRuntime runtime;
        private final UUID owner;
        private final long owed;
        private long revision;

        Fixture(UUID owner, long owed) {
            this.owner = owner;
            this.owed = owed;
            Clock clock = Clock.systemUTC();
            cache.loadAll(List.of(Claim.created(KEY, ClaimOwner.player(owner), clock.instant()),
                    Claim.created(NEIGHBOR, ClaimOwner.player(OWNER), clock.instant())));
            var store = new ClaimStore(repository, cache, Runnable::run);
            var service = new ClaimService(store, clock, key -> owed > 0 && key.equals(KEY),
                    key -> OptionalLong.of(owed));
            runtime = new PanelRuntime(() -> service, (ignored, packet) -> packets.add(packet));
            when(repository.delete(KEY)).thenReturn(commit);
            when(player.getUUID()).thenReturn(OWNER);
            when(player.getServer()).thenReturn(server);
            doAnswer(call -> { call.<Runnable>getArgument(0).run(); return null; }).when(server).execute(any(Runnable.class));
        }

        void open() {
            runtime.open(OWNER, 31);
            runtime.request(player, page(31, PanelPage.CLAIMS));
            revision = snapshot().revision();
            packets.clear();
        }

        void release(long id, String target) { requestRelease(31, revision, id, target); }

        void requestRelease(long book, long revision, long id, String target) {
            runtime.action(player, new PanelActionRequest(PanelProtocol.ACTION_VERSION, book, revision, id,
                    (byte) PanelAction.CLAIM_RELEASE.ordinal(), target));
        }

        PanelPayload snapshot() { return assertInstanceOf(PanelPayload.class, packets.getLast()); }

        PanelActionResultPayload result() {
            return assertInstanceOf(PanelActionResultPayload.class, packets.get(packets.size() - 2));
        }
    }
}
