package com.dave.nusacore.server.panel;

import com.dave.nusacore.core.currency.CurrencyMutation;
import com.dave.nusacore.core.currency.CurrencyReason;
import com.dave.nusacore.core.message.PanelText;
import com.dave.nusacore.core.panel.PanelAction;
import com.dave.nusacore.core.panel.PanelPage;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.core.quest.QuestService;
import com.dave.nusacore.core.storage.StorageResult;
import com.dave.nusacore.core.storage.sqlite.SqliteCurrencyRepository;
import com.dave.nusacore.core.storage.sqlite.SqliteQuestRepository;
import com.dave.nusacore.network.PanelActionRequest;
import com.dave.nusacore.network.PanelActionResultPayload;
import com.dave.nusacore.network.PanelPayload;
import com.dave.nusacore.network.PanelProtocol;
import com.dave.nusacore.network.PanelRequest;

import net.minecraft.SharedConstants;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * The contract page end to end against a real quest repository: the board, the viewer's takings and postings, and the
 * four moves the buttons send. This is the evidence that the page is a thin adapter over the commands' rules, not a
 * second copy of them.
 */
class PanelContractsTest {
    private static final UUID PUBLISHER = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID TAKER = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private static final String TITLE = "Escort the cart";

    @TempDir
    Path temp;

    /** Work the server thread would run. The test drains it on its own thread, where the static permission mock lives. */
    private final java.util.Queue<Runnable> serverTasks = new java.util.concurrent.ConcurrentLinkedQueue<>();

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void aContractMovesThroughPublishTakeReleaseAndCancel() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, PUBLISHER, 500);
        SqliteQuestRepository repository = repository(database);
        QuestService service = service(repository);
        try {
            var packets = new ArrayList<CustomPacketPayload>();
            MinecraftServer server = server();
            ServerPlayer publisher = player(PUBLISHER, server);
            ServerPlayer taker = player(TAKER, server);
            var runtime = new PanelRuntime(() -> null, () -> service, () -> null,
                    (ignored, packet) -> packets.add(packet));

            try (var permission = mockStatic(PermissionNodes.class)) {
                allow(permission, publisher);
                allow(permission, taker);

                runtime.open(PUBLISHER, 41);
                runtime.request(publisher, page(41, PanelPage.CONTRACTS));
                PanelPayload snapshot = last(packets);
                assertEquals(PanelPayload.READY, snapshot.readiness());
                assertTrue(snapshot.contracts().canPublish());
                assertTrue(snapshot.contracts().open().isEmpty(), "a new server has no open contract");

                packets.clear();
                runtime.action(publisher, action(41, snapshot.revision(), 1, PanelAction.QUEST_PUBLISH,
                        "BLOCK_BREAK|4|200|minecraft:stone|" + TITLE));
                PanelActionResultPayload published = awaitResult(packets);
                assertTrue(published.success(), published.messageKey());
                assertEquals(PanelText.questKey(com.dave.nusacore.core.quest.QuestResult.Status.PUBLISHED),
                        published.messageKey());
                snapshot = awaitSnapshot(packets);
                assertEquals(1, snapshot.contracts().published().size());
                assertEquals(TITLE, snapshot.contracts().published().get(0).title());
                assertEquals(200L, snapshot.contracts().published().get(0).escrow());
                assertTrue(snapshot.contracts().open().isEmpty(),
                        "the publisher's own contract is not on the takeable board");

                runtime.open(TAKER, 42);
                runtime.request(taker, page(42, PanelPage.CONTRACTS));
                snapshot = last(packets);
                assertEquals(1, snapshot.contracts().open().size());
                assertTrue(snapshot.contracts().canTake());
                assertFalse(snapshot.contracts().open().get(0).taken(), "nobody holds it yet");

                packets.clear();
                runtime.action(taker, action(42, snapshot.revision(), 2, PanelAction.QUEST_TAKE, TITLE));
                PanelActionResultPayload taken = awaitResult(packets);
                assertTrue(taken.success(), taken.messageKey());
                assertEquals(PanelText.questKey(com.dave.nusacore.core.quest.QuestResult.Status.TAKEN),
                        taken.messageKey());
                snapshot = awaitSnapshot(packets);
                assertEquals(1, snapshot.contracts().taken().size());
                assertTrue(snapshot.contracts().open().isEmpty(), "a taken contract leaves the board");

                packets.clear();
                runtime.action(taker, action(42, snapshot.revision(), 3, PanelAction.QUEST_RELEASE, TITLE));
                PanelActionResultPayload released = awaitResult(packets);
                assertTrue(released.success(), released.messageKey());
                snapshot = awaitSnapshot(packets);
                assertTrue(snapshot.contracts().taken().isEmpty());
                assertEquals(1, snapshot.contracts().open().size(), "released work returns to the board");

                packets.clear();
                runtime.request(publisher, page(41, PanelPage.CONTRACTS));
                snapshot = last(packets);
                assertEquals(1, snapshot.contracts().published().size());
                packets.clear();
                runtime.action(publisher, action(41, snapshot.revision(), 4, PanelAction.QUEST_CANCEL, TITLE));
                PanelActionResultPayload cancelled = awaitResult(packets);
                assertTrue(cancelled.success(), cancelled.messageKey());
                assertEquals(java.util.List.of(TITLE, "200"), cancelled.arguments(),
                        "a cancel names the title and the escrow that came back");
                snapshot = awaitSnapshot(packets);
                assertTrue(snapshot.contracts().published().isEmpty());
                assertEquals(500L, balance(database, PUBLISHER), "the escrow came back");
            }
        } finally {
            service.close();
        }
    }

    @Test
    void aTakeWithoutTheNodeNamesThePermissionAndChangesNothing() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, PUBLISHER, 500);
        SqliteQuestRepository repository = repository(database);
        QuestService service = service(repository);
        try {
            var packets = new ArrayList<CustomPacketPayload>();
            MinecraftServer server = server();
            ServerPlayer publisher = player(PUBLISHER, server);
            ServerPlayer taker = player(TAKER, server);
            var runtime = new PanelRuntime(() -> null, () -> service, () -> null,
                    (ignored, packet) -> packets.add(packet));
            try (var permission = mockStatic(PermissionNodes.class)) {
                allow(permission, publisher);
                allow(permission, taker);
                permission.when(() -> PermissionNodes.check(taker, PermissionNodes.QUEST_TAKE)).thenReturn(false);

                runtime.open(PUBLISHER, 51);
                runtime.request(publisher, page(51, PanelPage.CONTRACTS));
                PanelPayload snapshot = last(packets);
                packets.clear();
                runtime.action(publisher, action(51, snapshot.revision(), 1, PanelAction.QUEST_PUBLISH,
                        "BLOCK_BREAK|4|200|minecraft:stone|" + TITLE));
                assertTrue(awaitResult(packets).success());

                runtime.open(TAKER, 52);
                runtime.request(taker, page(52, PanelPage.CONTRACTS));
                snapshot = last(packets);
                assertFalse(snapshot.contracts().canTake(), "the button says the node is missing");
                packets.clear();
                runtime.action(taker, action(52, snapshot.revision(), 2, PanelAction.QUEST_TAKE, TITLE));
                PanelActionResultPayload refused = awaitResult(packets);
                assertFalse(refused.success());
                assertEquals(PanelText.questKey("no_permission"), refused.messageKey());
                assertEquals(300L, balance(database, PUBLISHER), "nothing moved");
            }
        } finally {
            service.close();
        }
    }

    // ---------------------------------------------------------------------------------------------------------

    private static PanelRequest page(long book, PanelPage page) {
        return new PanelRequest(PanelProtocol.PROTOCOL_VERSION, book, (byte) page.ordinal());
    }

    private static PanelActionRequest action(long book, long revision, long id, PanelAction action, String target) {
        return new PanelActionRequest(PanelProtocol.ACTION_VERSION, book, revision, id, (byte) action.ordinal(), target);
    }

    private static PanelPayload last(List<CustomPacketPayload> packets) {
        return assertInstanceOf(PanelPayload.class, packets.getLast());
    }

    private void pump() {
        Runnable task;
        while ((task = serverTasks.poll()) != null) task.run();
    }

    /** The action reply and the refreshed page arrive in that order; wait for the page before reading it. */
    private PanelPayload awaitSnapshot(List<CustomPacketPayload> packets) {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (System.nanoTime() < deadline) {
            pump();
            if (!packets.isEmpty() && packets.getLast() instanceof PanelPayload snapshot) return snapshot;
            Thread.onSpinWait();
        }
        fail("no refreshed panel page arrived: " + packets);
        return null;
    }

    private PanelActionResultPayload awaitResult(List<CustomPacketPayload> packets) {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (System.nanoTime() < deadline) {
            pump();
            for (int index = packets.size() - 1; index >= 0; index--) {
                if (packets.get(index) instanceof PanelActionResultPayload result) return result;
            }
            Thread.onSpinWait();
        }
        fail("no panel result arrived: " + packets);
        return null;
    }

    private static void allow(org.mockito.MockedStatic<PermissionNodes> permission, ServerPlayer player) {
        permission.when(() -> PermissionNodes.check(player, PermissionNodes.MENU_OPEN)).thenReturn(true);
        permission.when(() -> PermissionNodes.check(player, PermissionNodes.QUEST_LIST)).thenReturn(true);
        permission.when(() -> PermissionNodes.check(player, PermissionNodes.QUEST_TAKE)).thenReturn(true);
        permission.when(() -> PermissionNodes.check(player, PermissionNodes.QUEST_PUBLISH)).thenReturn(true);
        permission.when(() -> PermissionNodes.check(player, PermissionNodes.QUEST_CANCEL)).thenReturn(true);
    }

    private MinecraftServer server() {
        MinecraftServer server = mock(MinecraftServer.class);
        PlayerList players = mock(PlayerList.class);
        when(server.getPlayerList()).thenReturn(players);
        when(players.getPlayers()).thenReturn(List.of());
        when(players.getPlayer(any())).thenReturn(null);
        when(server.getProfileCache()).thenReturn(null);
        doAnswer(call -> {
            serverTasks.add(call.<Runnable>getArgument(0));
            return null;
        }).when(server).execute(any(Runnable.class));
        return server;
    }

    private static ServerPlayer player(UUID id, MinecraftServer server) {
        ServerPlayer player = mock(ServerPlayer.class);
        when(player.getUUID()).thenReturn(id);
        when(player.getServer()).thenReturn(server);
        when(player.hasDisconnected()).thenReturn(false);
        return player;
    }

    private static SqliteQuestRepository repository(Path database) throws Exception {
        return SqliteQuestRepository.open(database, Clock.fixed(NOW, ZoneOffset.UTC),
                Executors.newSingleThreadExecutor());
    }

    private static QuestService service(SqliteQuestRepository repository) {
        QuestService service = new QuestService(repository);
        StorageResult<?> loaded = service.load().join();
        assertTrue(loaded.ok(), loaded.detail());
        return service;
    }

    private static void grant(Path database, UUID player, long amount) throws Exception {
        SqliteCurrencyRepository currency = SqliteCurrencyRepository.open(database, "panel-contracts-test");
        try {
            assertTrue(currency.loadAll().join().ok());
            StorageResult<?> applied = currency.apply(new CurrencyMutation(UUID.randomUUID(), player, amount,
                    CurrencyReason.ADMIN_GRANT, null, NOW)).join();
            assertTrue(applied.ok(), applied.detail());
        } finally {
            currency.close();
        }
    }

    private static long balance(Path database, UUID player) throws Exception {
        SqliteCurrencyRepository currency = SqliteCurrencyRepository.open(database, "panel-contracts-test");
        try {
            StorageResult<com.dave.nusacore.core.currency.CurrencyRepository.CurrencySnapshot> loaded =
                    currency.loadAll().join();
            assertTrue(loaded.ok(), loaded.detail());
            return loaded.valueOrNull().balances().getOrDefault(player, 0L);
        } finally {
            currency.close();
        }
    }
}