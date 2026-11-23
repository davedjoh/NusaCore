package com.dave.nusacore.server.transport;

import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.core.storage.sqlite.CurrencySchema;
import com.dave.nusacore.core.storage.sqlite.SqliteDataSourceFactory;
import com.dave.nusacore.core.storage.sqlite.SqliteTransportRepository;
import com.dave.nusacore.core.storage.sqlite.TransportSchema;
import com.dave.nusacore.core.transport.TransportConfig;
import com.dave.nusacore.core.transport.TransportPolicy;
import com.dave.nusacore.core.transport.TransportRequest;
import com.dave.nusacore.core.transport.TransportResult;
import com.dave.nusacore.core.transport.TransportService;

import com.mojang.brigadier.CommandDispatcher;

import me.lucko.fabric.api.permissions.v0.PermissionCheckEvent;

import net.fabricmc.fabric.api.util.TriState;

import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.horse.Horse;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.Mockito.*;

/**
 * {@code /transport} through a real Brigadier dispatcher, the real permission gate, the real {@link TransportService},
 * and the real SQLite repository.
 *
 * <p>The animal is a mocked {@link Horse}: the command only reads its UUID and type, and the lookup path is exercised
 * through the real {@link TransportRuntime#target} so the crosshair branch is covered rather than stubbed.
 */
class TransportCommandsTest {
    private static final UUID OWNER = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID HORSE = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final Instant NOW = Instant.parse("2026-06-01T10:00:00Z");

    private static final TransportPolicy POLICY = new TransportPolicy(500, 0);

    private static final AtomicReference<Set<String>> GRANTED = new AtomicReference<>(Set.of());

    static {
        PermissionCheckEvent.EVENT.register((source, permission) -> {
            if (!permission.startsWith("nusacore.transport.")) {
                return TriState.DEFAULT;
            }
            return GRANTED.get().contains(permission) ? TriState.TRUE : TriState.FALSE;
        });
    }

    @org.junit.jupiter.api.BeforeAll
    static void bootstrap() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @TempDir
    Path temp;

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private Path database;
    private TransportService service;
    private TransportCommands commands;
    private ServerPlayer player;
    private Horse horse;
    private final CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();

    @AfterEach
    void tearDown() {
        GRANTED.set(Set.of());
        TransportRuntime.clear();
        if (service != null) service.close();
        worker.shutdownNow();
    }

    @Test
    void theCommandRegistersAndNeverTakesOverAnExistingName() {
        setUp(true);

        assertNotNull(dispatcher.getRoot().getChild(TransportCommands.COMMAND));

        CommandDispatcher<CommandSourceStack> occupied = new CommandDispatcher<>();
        var existing = occupied.register(com.mojang.brigadier.builder.LiteralArgumentBuilder
                .<CommandSourceStack>literal(TransportCommands.COMMAND).executes(context -> 7));
        new TransportCommands(() -> service, source -> player).register(occupied);
        assertSame(existing, occupied.getRoot().getChild(TransportCommands.COMMAND));
    }

    @Test
    void everyTransportCommandIsDeniedWithoutItsNode() throws Exception {
        setUp(true);

        for (String command : List.of("transport", "transport list", "transport register", "transport release 1")) {
            RecordingSource each = new RecordingSource();
            assertEquals(0, execute(command, each), command);
            assertEquals(List.of(text(Messages.NO_PERMISSION)), each.messages, command);
        }
    }

    @Test
    void registeringChargesTheWalletAndListsTheAnimal() throws Exception {
        setUp(true);
        grant(PermissionNodes.TRANSPORT_REGISTER, PermissionNodes.TRANSPORT_LIST);

        RecordingSource registered = run("transport register");
        assertEquals(List.of(text(Messages.TRANSPORT_REGISTERED, "horse", 500L)), registered.messages);
        assertEquals(500, wallet(OWNER), "1000 granted, 500 spent");

        RecordingSource listed = run("transport list");
        assertEquals(1, listed.messages.size(), listed.messages.toString());
        assertTrue(listed.messages.get(0).startsWith("#1 horse"), listed.messages.get(0));
    }

    @Test
    void anUnpricedServerRefusesAndSaysWhy() throws Exception {
        setUp(false);
        grant(PermissionNodes.TRANSPORT_REGISTER);

        RecordingSource refused = run("transport register");

        assertEquals(List.of(text(Messages.TRANSPORT_NOT_CONFIGURED)), refused.messages);
        assertEquals(1_000, wallet(OWNER), "a refused purchase must not charge");
    }

    @Test
    void registeringWithNothingInSightSaysSo() throws Exception {
        setUp(true);
        grant(PermissionNodes.TRANSPORT_REGISTER);
        doReturn(null).when(player).pick(anyDouble(), anyFloat(), anyBoolean());

        RecordingSource refused = run("transport register");

        assertEquals(List.of(text(Messages.TRANSPORT_NO_TARGET)), refused.messages);
    }

    @Test
    void theSecondRegistrationOfTheSameAnimalIsRefused() throws Exception {
        setUp(true);
        grant(PermissionNodes.TRANSPORT_REGISTER);
        run("transport register");

        RecordingSource second = run("transport register");

        assertEquals(List.of(text(Messages.TRANSPORT_ALREADY_REGISTERED)), second.messages);
        assertEquals(500, wallet(OWNER), "the second attempt must not charge");
    }

    @Test
    void releasingByListNumberDropsTheLicence() throws Exception {
        setUp(true);
        grant(PermissionNodes.TRANSPORT_REGISTER, PermissionNodes.TRANSPORT_RELEASE, PermissionNodes.TRANSPORT_LIST);
        run("transport register");

        RecordingSource released = run("transport release 1");

        assertEquals(List.of(text(Messages.TRANSPORT_RELEASED, "horse")), released.messages);
        assertTrue(service.registrationsOf(OWNER).isEmpty());
        assertEquals(500, wallet(OWNER), "a release refunds nothing");
    }

    @Test
    void anOutOfRangeLicenceNumberIsRefused() throws Exception {
        setUp(true);
        grant(PermissionNodes.TRANSPORT_REGISTER, PermissionNodes.TRANSPORT_RELEASE);
        run("transport register");

        RecordingSource refused = run("transport release 4");

        assertEquals(List.of(text(Messages.TRANSPORT_UNKNOWN)), refused.messages);
    }

    @Test
    void anEmptyListSaysSo() throws Exception {
        setUp(true);
        grant(PermissionNodes.TRANSPORT_LIST);

        RecordingSource listed = run("transport");

        assertEquals(List.of(text(Messages.TRANSPORT_NONE)), listed.messages);
    }

    @Test
    void theLicenceNumberIsSuggested() throws Exception {
        setUp(true);
        grant(PermissionNodes.TRANSPORT_REGISTER, PermissionNodes.TRANSPORT_RELEASE, PermissionNodes.TRANSPORT_LIST);
        run("transport register");

        assertEquals(List.of("1"), suggestions("transport release "));
    }

    @Test
    void aDeathDropsTheLicenceThroughTheRuntimeHook() throws Exception {
        setUp(true);
        grant(PermissionNodes.TRANSPORT_REGISTER);
        run("transport register");

        TransportRuntime.releaseOnDeath(HORSE);
        awaitIdle();

        assertTrue(service.registrationsOf(OWNER).isEmpty(), "the death hook releases the licence");
        assertEquals(500, wallet(OWNER), "and refunds nothing");
    }

    // ---------------------------------------------------------------------------------------------------------

    private void setUp(boolean configured) {
        try {
            database = temp.resolve("economy.db");
            try (Connection connection = SqliteDataSourceFactory.create(database).getConnection()) {
                CurrencySchema.apply(connection);
                TransportSchema.apply(connection);
                try (PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO currency_wallets (player_uuid, balance) VALUES (?, ?)")) {
                    statement.setString(1, OWNER.toString());
                    statement.setLong(2, 1_000);
                    statement.executeUpdate();
                }
            }

            TransportConfig config = configured
                    ? new TransportConfig(java.util.OptionalLong.of(500), java.util.OptionalInt.empty())
                    : TransportConfig.unconfigured();
            service = new TransportService(
                    SqliteTransportRepository.open(database, Clock.fixed(NOW, ZoneOffset.UTC), worker),
                    () -> config.policy().orElse(TransportPolicy.none()));
            assertTrue(service.load().join().ok());
            assertTrue(service.ready());
            TransportRuntime.install(service);
        } catch (Exception failure) {
            throw new AssertionError(failure);
        }

        horse = mock(Horse.class);
        when(horse.getUUID()).thenReturn(HORSE);
        doReturn(EntityType.HORSE).when(horse).getType();
        when(horse.getX()).thenReturn(0.0);
        when(horse.getY()).thenReturn(64.0);
        when(horse.getZ()).thenReturn(0.0);

        player = mock(ServerPlayer.class);
        when(player.getUUID()).thenReturn(OWNER);
        doReturn(null).when(player).getVehicle();
        // Build the hit result before stubbing: its constructor reads the horse's position, and a mock call made
        // inside another stubbing expression is what Mockito reports as an unfinished stub.
        EntityHitResult aimed = new EntityHitResult(horse);
        doReturn(aimed).when(player).pick(anyDouble(), anyFloat(), anyBoolean());
        when(player.getName()).thenReturn(Component.literal("alice"));

        MinecraftServer server = mock(MinecraftServer.class);
        PlayerList players = mock(PlayerList.class);
        when(server.getPlayerList()).thenReturn(players);
        when(players.getPlayer(OWNER)).thenReturn(player);
        when(players.getPlayerByName("alice")).thenReturn(player);

        commands = new TransportCommands(() -> service, source -> player);
        commands.register(dispatcher);
    }

    private RecordingSource run(String command) throws Exception {
        RecordingSource source = new RecordingSource();
        assertEquals(1, execute(command, source), command);
        await(source);
        return source;
    }

    /** Waits for the storage worker to finish whatever the last request queued. */
    private static void awaitIdle() {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (System.nanoTime() < deadline) {
            Thread.onSpinWait();
        }
    }

    private long wallet(UUID player) {
        try (Connection connection = SqliteDataSourceFactory.create(database).getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT balance FROM currency_wallets WHERE player_uuid = ?")) {
            statement.setString(1, player.toString());
            try (ResultSet row = statement.executeQuery()) {
                return row.next() ? row.getLong(1) : 0L;
            }
        } catch (Exception failure) {
            throw new AssertionError(failure);
        }
    }

    private static void await(RecordingSource source) {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (source.messages.isEmpty() && System.nanoTime() < deadline) {
            Thread.onSpinWait();
        }
        assertFalse(source.messages.isEmpty(), "the command never answered");
    }

    private int execute(String command, RecordingSource source) throws Exception {
        return dispatcher.execute(command, stack(source));
    }

    private List<String> suggestions(String command) throws Exception {
        var parsed = dispatcher.parse(command, stack(new RecordingSource()));
        return dispatcher.getCompletionSuggestions(parsed).join().getList().stream()
                .map(com.mojang.brigadier.suggestion.Suggestion::getText)
                .toList();
    }

    private static void grant(String... nodes) {
        GRANTED.set(Set.of(nodes));
    }

    private static String text(String key, Object... arguments) {
        return MessageText.component(key, arguments).getString();
    }

    private static CommandSourceStack stack(CommandSource source) {
        return new CommandSourceStack(source, Vec3.ZERO, Vec2.ZERO, null, 0, "test",
                Component.literal("test"), null, null);
    }

    private static final class RecordingSource implements CommandSource {
        private final List<String> messages = Collections.synchronizedList(new ArrayList<>());

        @Override
        public void sendSystemMessage(Component message) {
            messages.add(message.getString());
        }

        @Override
        public boolean acceptsSuccess() {
            return true;
        }

        @Override
        public boolean acceptsFailure() {
            return true;
        }

        @Override
        public boolean shouldInformAdmins() {
            return false;
        }
    }
}
