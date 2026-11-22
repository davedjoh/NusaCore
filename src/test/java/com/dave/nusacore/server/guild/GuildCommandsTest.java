package com.dave.nusacore.server.guild;

import com.dave.nusacore.core.guild.Guild;
import com.dave.nusacore.core.guild.GuildConfig;
import com.dave.nusacore.core.guild.GuildRole;
import com.dave.nusacore.core.guild.GuildService;
import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.core.storage.sqlite.CurrencySchema;
import com.dave.nusacore.core.storage.sqlite.GuildSchema;
import com.dave.nusacore.core.storage.sqlite.SqliteDataSourceFactory;
import com.dave.nusacore.core.storage.sqlite.SqliteGuildRepository;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.CommandDispatcher;

import me.lucko.fabric.api.permissions.v0.PermissionCheckEvent;

import net.fabricmc.fabric.api.util.TriState;

import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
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
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * {@code /guild} through a real Brigadier dispatcher, the real permission gate, the real {@link GuildService}, and the
 * real SQLite repository.
 *
 * <p>Only the command source and the player lookup are replaced. Everything between the typed command and the database
 * is production code, so a command that reports success has genuinely committed and the wallet really moved.
 */
class GuildCommandsTest {
    private static final UUID OWNER = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID MEMBER = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final Instant NOW = Instant.parse("2026-05-06T07:08:09Z");

    private static final GuildConfig CONFIG = new GuildConfig(
            OptionalLong.of(500), OptionalLong.of(100), OptionalLong.of(50), OptionalInt.of(50), OptionalInt.of(4));

    /** Answers only NusaCore guild nodes, so this test cannot mask the no-provider fallback of other packages. */
    private static final AtomicReference<Set<String>> GRANTED = new AtomicReference<>(Set.of());

    static {
        PermissionCheckEvent.EVENT.register((source, permission) -> {
            if (!permission.startsWith("nusacore.guild.")) {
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
    private UUID actor = OWNER;
    private Path database;
    private GuildService service;
    private GuildCommands commands;
    private final CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();

    @AfterEach
    void tearDown() {
        GRANTED.set(Set.of());
        if (service != null) service.close();
        worker.shutdownNow();
    }

    @Test
    void theCommandRegistersAndNeverTakesOverAnExistingName() {
        setUp(true);

        assertNotNull(dispatcher.getRoot().getChild(GuildCommands.COMMAND));

        CommandDispatcher<CommandSourceStack> occupied = new CommandDispatcher<>();
        var existing = occupied.register(com.mojang.brigadier.builder.LiteralArgumentBuilder
                .<CommandSourceStack>literal(GuildCommands.COMMAND).executes(context -> 7));
        new GuildCommands(() -> service, source -> actor, source -> null).register(occupied);
        assertSame(existing, occupied.getRoot().getChild(GuildCommands.COMMAND));
    }

    @Test
    void everyGuildCommandIsDeniedWithoutItsNode() throws Exception {
        setUp(true);

        for (String command : List.of("guild", "guild list", "guild create Nusa", "guild invite bob",
                "guild accept Nusa", "guild leave", "guild disband confirm", "guild rename Other")) {
            RecordingSource each = new RecordingSource();
            assertEquals(0, execute(command, each), command);
            assertEquals(List.of(text(Messages.NO_PERMISSION)), each.messages, command);
        }
    }

    @Test
    void creatingAGuildChargesTheWalletAndReportsTheRecordedPrice() throws Exception {
        setUp(true);
        grant(PermissionNodes.GUILD_CREATE);

        RecordingSource source = run("guild create Nusa");

        assertEquals(List.of(text(Messages.GUILD_CREATED, "Nusa", 500L)), source.messages);
        assertEquals(500, service.guildOf(OWNER).orElseThrow().purchasePrice());
        assertEquals(500, wallet(OWNER), "1000 granted, 500 spent");
    }

    @Test
    void aSecondGuildIsRefusedByTheOneGuildRule() throws Exception {
        setUp(true);
        grant(PermissionNodes.GUILD_CREATE);
        run("guild create Nusa");

        RecordingSource second = run("guild create Second");

        assertEquals(List.of(text(Messages.GUILD_ALREADY_IN_GUILD)), second.messages);
        assertEquals(500, wallet(OWNER), "a refused create must not charge");
    }

    @Test
    void inviteAcceptKickAndLeaveFollowTheRoles() throws Exception {
        setUp(true);
        grant(PermissionNodes.GUILD_CREATE, PermissionNodes.GUILD_INVITE, PermissionNodes.GUILD_ACCEPT,
                PermissionNodes.GUILD_LEAVE, PermissionNodes.GUILD_KICK);
        run("guild create Nusa");

        RecordingSource invited = run("guild invite bob");
        assertEquals(List.of(text(Messages.GUILD_INVITED, "bob", "Nusa")), invited.messages);
        assertEquals(1, service.invitesOf(MEMBER).size());

        actor = MEMBER;
        RecordingSource joined = run("guild accept Nusa");
        assertEquals(List.of(text(Messages.GUILD_JOINED, "Nusa")), joined.messages);
        assertEquals(GuildRole.MEMBER, service.guildOf(MEMBER).orElseThrow().roleOf(MEMBER).orElseThrow());

        // A member cannot kick, whatever the node says; the rule is ownership.
        RecordingSource memberKick = run("guild kick " + OWNER);
        assertEquals(List.of(text(Messages.GUILD_NOT_OWNER, "Nusa")), memberKick.messages);

        RecordingSource memberLeave = run("guild leave");
        assertEquals(List.of(text(Messages.GUILD_LEFT, "Nusa")), memberLeave.messages);
        assertTrue(service.guildOf(MEMBER).isEmpty());

        actor = OWNER;
        RecordingSource ownerLeave = run("guild leave");
        assertEquals(List.of(text(Messages.GUILD_OWNER_CANNOT_LEAVE)), ownerLeave.messages);
    }

    @Test
    void transferAndDisbandBothRequireTheConfirmStep() throws Exception {
        setUp(true);
        grant(PermissionNodes.GUILD_CREATE, PermissionNodes.GUILD_INVITE, PermissionNodes.GUILD_ACCEPT,
                PermissionNodes.GUILD_TRANSFER, PermissionNodes.GUILD_DISBAND);
        run("guild create Nusa");
        run("guild invite bob");
        actor = MEMBER;
        run("guild accept Nusa");
        actor = OWNER;

        RecordingSource prompt = run("guild transfer bob");
        assertEquals(List.of(text(Messages.GUILD_CONFIRM_TRANSFER, "bob")), prompt.messages,
                "the prompt alone moves nothing");

        RecordingSource confirmed = run("guild transfer bob confirm");
        assertEquals(List.of(text(Messages.GUILD_OWNERSHIP_TRANSFERRED, "bob", "Nusa")), confirmed.messages);
        assertEquals(MEMBER, service.guildOf(MEMBER).orElseThrow().ownerId());

        RecordingSource notOwner = run("guild disband confirm");
        assertEquals(List.of(text(Messages.GUILD_NOT_OWNER, "Nusa")), notOwner.messages);

        actor = MEMBER;
        RecordingSource disbanded = run("guild disband confirm");
        assertEquals(List.of(text(Messages.GUILD_DISBANDED, "Nusa", 250L)), disbanded.messages);
        assertTrue(service.guildOf(MEMBER).isEmpty());
        assertEquals(250, wallet(MEMBER), "the refund follows the owner who disbanded, not the original buyer");
    }

    @Test
    void infoShowsTheGuildTheOwnerAndTheMemberMarker() throws Exception {
        setUp(true);
        grant(PermissionNodes.GUILD_CREATE, PermissionNodes.GUILD_INFO);
        run("guild create Nusa");

        RecordingSource source = run("guild info");

        assertEquals(List.of(text(Messages.GUILD_INFO_HEADER, "Nusa", 1),
                text(Messages.GUILD_INFO_OWNER, "alice"),
                text(Messages.GUILD_INFO_MEMBERS, "alice*")), source.messages);
    }

    @Test
    void playerAndGuildArgumentsSuggestWhatExists() throws Exception {
        setUp(true);
        grant(PermissionNodes.GUILD_CREATE, PermissionNodes.GUILD_INFO);

        assertEquals(List.of("alice", "bob"), suggestions("guild invite "), "invite suggests online players");
        assertEquals(List.of("alice", "bob"), suggestions("guild kick "), "kick suggests online players");

        run("guild create Nusa");

        assertEquals(List.of("Nusa"), suggestions("guild info "), "info suggests existing guilds");
        assertEquals(List.of("Nusa"), suggestions("guild accept "), "accept suggests existing guilds");
    }

    @Test
    void anUnconfiguredServerRefusesCreationAndNamesTheMissingSetting() throws Exception {
        setUp(false);
        grant(PermissionNodes.GUILD_CREATE);

        RecordingSource source = run("guild create Nusa");

        assertEquals(List.of(text(Messages.GUILD_NOT_CONFIGURED, "creationPrice")), source.messages);
    }

    // ---------------------------------------------------------------------------------------------------------

    private void setUp(boolean configured) {
        try {
            database = temp.resolve("economy.db");
            // Seed the wallet directly: currency durability is covered by its own suite, and this test is about the
            // command wiring. The guild purchase below still goes through the real ledger path.
            try (Connection connection = SqliteDataSourceFactory.create(database).getConnection()) {
                CurrencySchema.apply(connection);
                GuildSchema.apply(connection);
                try (PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO currency_wallets (player_uuid, balance) VALUES (?, ?)")) {
                    statement.setString(1, OWNER.toString());
                    statement.setLong(2, 1_000);
                    statement.executeUpdate();
                }
            }

            GuildConfig config = configured ? CONFIG : GuildConfig.unconfigured();
            service = new GuildService(
                    SqliteGuildRepository.open(database, config, Clock.fixed(NOW, ZoneOffset.UTC), worker), config);
            assertTrue(service.load().join().ok());
            assertTrue(service.ready());
        } catch (Exception failure) {
            throw new AssertionError(failure);
        }

        MinecraftServer server = mock(MinecraftServer.class);
        PlayerList players = mock(PlayerList.class);
        when(server.getPlayerList()).thenReturn(players);
        ServerPlayer alice = mock(ServerPlayer.class);
        when(alice.getUUID()).thenReturn(OWNER);
        when(alice.getName()).thenReturn(Component.literal("alice"));
        when(alice.getGameProfile()).thenReturn(new GameProfile(OWNER, "alice"));
        ServerPlayer bob = mock(ServerPlayer.class);
        when(bob.getUUID()).thenReturn(MEMBER);
        when(bob.getName()).thenReturn(Component.literal("bob"));
        when(bob.getGameProfile()).thenReturn(new GameProfile(MEMBER, "bob"));
        when(players.getPlayerByName("alice")).thenReturn(alice);
        when(players.getPlayerByName("bob")).thenReturn(bob);
        when(players.getPlayer(OWNER)).thenReturn(alice);
        when(players.getPlayer(MEMBER)).thenReturn(bob);
        when(players.getPlayers()).thenReturn(List.of(alice, bob));

        commands = new GuildCommands(() -> service, source -> actor, source -> server);
        commands.register(dispatcher);
    }

    /** Runs one command with a fresh recorder and waits for its answer, so the next step sees the committed state. */
    private RecordingSource run(String command) throws Exception {
        RecordingSource source = new RecordingSource();
        assertEquals(1, execute(command, source), command);
        await(source);
        return source;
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

    /** The tab-completion the client would show after typing {@code command}. */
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
