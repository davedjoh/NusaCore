package com.dave.nusacore.server.economy;

import com.dave.nusacore.core.currency.CurrencyRepository;
import com.dave.nusacore.core.currency.CurrencyRepository.ReasonTotal;
import com.dave.nusacore.core.currency.CurrencyService;
import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.core.storage.StorageFailure;
import com.dave.nusacore.core.storage.StorageResult;

import com.mojang.brigadier.CommandDispatcher;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.SharedConstants;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** {@code /economy stats} through a real dispatcher and a real service over a mocked repository. */
class EconomyCommandsTest {
    private static final UUID ALICE = UUID.fromString("77777777-7777-7777-7777-777777777777");
    private static final UUID BOB = UUID.fromString("88888888-8888-8888-8888-888888888888");
    private static final Instant NOW = Instant.parse("2026-12-10T10:00:00Z");

    private final CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
    private final List<String> answers = new ArrayList<>();
    private final MinecraftServer server = mock(MinecraftServer.class);
    private MockedStatic<PermissionNodes> permissions;
    private CurrencyRepository repository;
    private CurrencyService service;
    private ServerPlayer player;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    void setup() {
        repository = mock(CurrencyRepository.class);
        when(repository.loadAll()).thenReturn(java.util.concurrent.CompletableFuture.completedFuture(
                StorageResult.success(new CurrencyRepository.CurrencySnapshot(Map.of(ALICE, 100L, BOB, 50L),
                        List.of()))));
        service = new CurrencyService(repository, Runnable::run);
        assertTrue(service.load().join().ok());
        permissions = mockStatic(PermissionNodes.class);
        doAnswer(call -> {
            ((Runnable) call.getArgument(0)).run();
            return null;
        }).when(server).execute(any(Runnable.class));
        player = mockPlayer();
        dispatcher.register(new EconomyCommands(() -> service, () -> NOW).builder());
    }

    @AfterEach
    void closeMocks() {
        permissions.close();
    }

    @Test
    void theReportShowsDistributionAndTheWindowFlow() throws Exception {
        grant(true);
        when(repository.reasonTotals(any())).thenReturn(java.util.concurrent.CompletableFuture.completedFuture(
                StorageResult.success(List.of(new ReasonTotal("SHOP_SALE", 300), new ReasonTotal("TAX_CLAIM", -40)))));

        assertEquals(1, execute("economy stats"));

        assertEquals(List.of(
                MessageText.component(Messages.ECONOMY_SUPPLY, 2, 150L, 50L, 50L, 100L, 67).getString(),
                MessageText.component(Messages.ECONOMY_FLOW, 7, 300L, 40L, 260L).getString(),
                MessageText.component(Messages.ECONOMY_TOP, "SHOP_SALE 300", "TAX_CLAIM 40").getString()), answers);
    }

    @Test
    void theDaysArgumentMovesTheWindowAndTheDefaultIsSeven() throws Exception {
        grant(true);
        when(repository.reasonTotals(any())).thenReturn(java.util.concurrent.CompletableFuture.completedFuture(
                StorageResult.success(List.of())));

        execute("economy stats 30");
        ArgumentCaptor<Instant> since = ArgumentCaptor.forClass(Instant.class);
        verify(repository).reasonTotals(since.capture());
        assertEquals(NOW.minus(Duration.ofDays(30)), since.getValue());

        answers.clear();
        execute("economy stats");
        verify(repository, times(2)).reasonTotals(since.capture());
        assertEquals(NOW.minus(Duration.ofDays(7)), since.getValue());
    }

    @Test
    void aFailedLedgerReadDoesNotPrintAPartialReport() throws Exception {
        grant(true);
        when(repository.reasonTotals(any())).thenReturn(java.util.concurrent.CompletableFuture.completedFuture(
                StorageResult.failure(StorageFailure.FAILURE, "boom")));

        assertEquals(1, execute("economy stats"));
        assertEquals(List.of(MessageText.component(Messages.CURRENCY_STORAGE_ERROR).getString()), answers);
    }

    @Test
    void theProgressReportUsesPlaytimeBetweenSnapshots() throws Exception {
        grant(true);
        when(repository.playerDaysSince(any())).thenReturn(java.util.concurrent.CompletableFuture.completedFuture(
                StorageResult.success(List.of(
                        new CurrencyRepository.PlayerDay("2026-12-08", ALICE, 100, 0),
                        new CurrencyRepository.PlayerDay("2026-12-09", ALICE, 300, 72000)))));

        assertEquals(1, execute("economy progress"));
        assertEquals(List.of(MessageText.component(Messages.ECONOMY_PROGRESS, 7, 1, 1, 200L, 200L, 0)
                .getString()), answers);

        ArgumentCaptor<String> since = ArgumentCaptor.forClass(String.class);
        verify(repository).playerDaysSince(since.capture());
        assertEquals("2026-12-03", since.getValue(), "seven WITA days before the injected clock");
    }

    @Test
    void progressSaysSoWhenNoPlayerHasTwoSnapshotsYet() throws Exception {
        grant(true);
        when(repository.playerDaysSince(any())).thenReturn(java.util.concurrent.CompletableFuture.completedFuture(
                StorageResult.success(List.of())));

        assertEquals(1, execute("economy progress"));
        assertEquals(List.of(MessageText.component(Messages.ECONOMY_PROGRESS_EMPTY).getString()), answers);
    }

    @Test
    void theReportNeedsItsOwnNode() throws Exception {
        grant(false);
        assertEquals(0, execute("economy stats"));
        assertEquals(List.of(Messages.noPermission().getString()), answers);
    }

    // ---------------------------------------------------------------------------------------------------------

    private void grant(boolean allowed) {
        permissions.when(() -> PermissionNodes.check(any(CommandSourceStack.class), eq(PermissionNodes.ECONOMY_STATS)))
                .thenReturn(allowed);
    }

    private int execute(String command) throws Exception {
        return dispatcher.execute(command, stack());
    }

    private CommandSourceStack stack() {
        return new CommandSourceStack(player, Vec3.ZERO, Vec2.ZERO, null, 0, "test",
                Component.literal("test"), server, player);
    }

    private ServerPlayer mockPlayer() {
        ServerPlayer actor = mock(ServerPlayer.class);
        when(actor.getUUID()).thenReturn(ALICE);
        when(actor.getServer()).thenReturn(server);
        when(actor.acceptsSuccess()).thenReturn(true);
        when(actor.acceptsFailure()).thenReturn(true);
        when(actor.shouldInformAdmins()).thenReturn(false);
        doAnswer(call -> {
            answers.add(call.<Component>getArgument(0).getString());
            return null;
        }).when(actor).sendSystemMessage(any(Component.class));
        return actor;
    }
}