package com.dave.nusacore.server.quest;

import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.core.quest.QuestDefinition;
import com.dave.nusacore.core.quest.QuestItemReward;
import com.dave.nusacore.core.quest.QuestObjective;
import com.dave.nusacore.core.quest.QuestObjectiveKind;
import com.dave.nusacore.core.quest.QuestRequest;
import com.dave.nusacore.core.quest.QuestReward;
import com.dave.nusacore.core.quest.QuestService;
import com.dave.nusacore.core.storage.sqlite.CurrencySchema;
import com.dave.nusacore.core.storage.sqlite.GuildSchema;
import com.dave.nusacore.core.storage.sqlite.QuestSchema;
import com.dave.nusacore.core.storage.sqlite.SqliteDataSourceFactory;
import com.dave.nusacore.core.storage.sqlite.SqliteQuestRepository;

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
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * {@code /quest} through a real Brigadier dispatcher, the real permission gate, the real {@link QuestService}, and the
 * real SQLite repository.
 *
 * <p>Only the command source and the player lookup are replaced. Everything between the typed command and the database
 * is production code, so a command that reports success has genuinely committed and the wallet really moved.
 */
class QuestCommandsTest {
    private static final UUID OWNER = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID MEMBER = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final Instant NOW = Instant.parse("2026-06-01T10:00:00Z");

    /** Answers only NusaCore quest nodes, so this test cannot mask the no-provider fallback of other packages. */
    private static final AtomicReference<Set<String>> GRANTED = new AtomicReference<>(Set.of());

    static {
        PermissionCheckEvent.EVENT.register((source, permission) -> {
            if (!permission.startsWith("nusacore.quest.")) {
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
    private QuestService service;
    private QuestCommands commands;
    private final CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();

    @AfterEach
    void tearDown() {
        GRANTED.set(Set.of());
        if (service != null) service.close();
        worker.shutdownNow();
    }

    @Test
    void theCommandRegistersAndNeverTakesOverAnExistingName() {
        setUp();

        assertNotNull(dispatcher.getRoot().getChild(QuestCommands.COMMAND));

        CommandDispatcher<CommandSourceStack> occupied = new CommandDispatcher<>();
        var existing = occupied.register(com.mojang.brigadier.builder.LiteralArgumentBuilder
                .<CommandSourceStack>literal(QuestCommands.COMMAND).executes(context -> 7));
        new QuestCommands(() -> service, () -> null, source -> actor, source -> null).register(occupied);
        assertSame(existing, occupied.getRoot().getChild(QuestCommands.COMMAND));
    }

    @Test
    void helpOffersClickableTemplatesAndHidesWhatTheCallerCannotRun() throws Exception {
        setUp();

        RecordingSource player = run("quest help");
        assertTrue(player.messages.stream().anyMatch(line -> line.startsWith("/quest info")),
                "a player sees the commands they can run");
        assertTrue(player.messages.stream().noneMatch(line -> line.contains("/quest create")),
                "an admin template is not shown without the node");

        grant(PermissionNodes.QUEST_ADMIN, PermissionNodes.QUEST_PUBLISH, PermissionNodes.QUEST_TAKE);
        RecordingSource admin = run("quest help");
        assertTrue(admin.messages.stream().anyMatch(line ->
                line.startsWith("/quest create personal block_break")), "create template is shown to an admin");
        assertTrue(admin.messages.stream().anyMatch(line -> line.startsWith("/quest edit")),
                "edit template is shown to an admin");
        assertTrue(admin.messages.stream().anyMatch(line -> line.startsWith("/quest publish")),
                "publish template is shown to a player who may publish");
    }

    @Test
    void everyQuestCommandIsDeniedWithoutItsNode() throws Exception {
        setUp();

        for (String command : List.of("quest", "quest list", "quest info", "quest points",
                "quest create personal block_break minecraft:stone 5 0 100 0 Kill",
                "quest delete Kill",
                "quest grant bob 1 Kill")) {
            RecordingSource each = new RecordingSource();
            assertEquals(0, execute(command, each), command);
            assertEquals(List.of(text(Messages.NO_PERMISSION)), each.messages, command);
        }
    }

    @Test
    void creatingAQuestStoresItAndListsIt() throws Exception {
        setUp();
        grant(PermissionNodes.QUEST_ADMIN, PermissionNodes.QUEST_LIST);

        RecordingSource created = run("quest create personal block_break minecraft:stone 5 0 100 0 Kill five");
        assertEquals(1, created.messages.size());
        assertTrue(created.messages.get(0).contains("Kill five"), created.messages.get(0));

        assertEquals(1, service.definitions().size());
        QuestDefinition definition = service.definitions().get(0);
        assertEquals(5, definition.target());
        assertEquals(100, definition.reward().scrip());
        assertEquals(QuestObjectiveKind.BLOCK_BREAK, definition.objective().kind());
        assertEquals("minecraft:stone", definition.objective().subject(),
                "the subject is stored, so the quest counts stone and not every block");

        RecordingSource listed = run("quest list");
        assertEquals(List.of(text(Messages.QUEST_LIST_ENTRY, "Kill five", "break minecraft:stone", 5L, "personal")),
                listed.messages);
    }

    @Test
    void grantingProgressCompletesTheQuestAndPaysScrip() throws Exception {
        setUp();
        grant(PermissionNodes.QUEST_ADMIN);
        run("quest create personal admin any 3 0 250 0 Ship it");
        UUID questId = service.definitions().get(0).id();

        RecordingSource completed = run("quest grant alice 3 Ship it");

        assertEquals(List.of(text(Messages.QUEST_COMPLETED_REWARD, "Ship it", "250 Scrip")), completed.messages);
        assertEquals(1_250, wallet(OWNER), "1000 seeded + 250 reward, paid once on completion");
        assertTrue(service.progress(questId, OWNER).rewarded());

        RecordingSource again = run("quest grant alice 1 Ship it");
        assertEquals(List.of(text(Messages.QUEST_ALREADY_REWARDED, "Ship it")), again.messages);
        assertEquals(1_250, wallet(OWNER), "a second grant must not pay again");
    }

    @Test
    void infoAndPointsReadTheCommittedView() throws Exception {
        setUp();
        grant(PermissionNodes.QUEST_ADMIN, PermissionNodes.QUEST_INFO);
        run("quest create personal admin any 3 0 250 0 Ship it");
        UUID questId = service.definitions().get(0).id();
        run("quest grant alice 3 Ship it");

        RecordingSource info = run("quest info");
        assertEquals(List.of(text(Messages.QUEST_INFO_HEADER, "Ship it", "personal"),
                text(Messages.QUEST_INFO_OBJECTIVE, "administrator grant", 3L),
                text(Messages.QUEST_INFO_PROGRESS, 3L, 3L),
                text(Messages.QUEST_INFO_REWARD, "250 Scrip")), info.messages);

        RecordingSource points = run("quest points");
        assertEquals(List.of(text(Messages.QUEST_INFO_POINTS, 0L, 0L)), points.messages);
    }

    @Test
    void everyArgumentWithAKnownValueSetSuggestsIt() throws Exception {
        setUp();
        grant(PermissionNodes.QUEST_ADMIN, PermissionNodes.QUEST_LIST);

        // Brigadier sorts completions by text, so the expectation is alphabetical, not declaration order.
        assertEquals(List.of("guild", "personal"), suggestions("quest create "));
        assertEquals(List.of("admin", "block_break", "block_place", "entity_breed", "entity_kill", "item_consume",
                "item_craft", "item_pickup"), suggestions("quest create personal "));

        // The subject position offers the "any" literal plus the ids the chosen kind can match.
        List<String> blockSubjects = suggestions("quest create personal block_break ");
        assertTrue(blockSubjects.contains("any"),
                "the any literal is offered so counting every block is a deliberate choice");
        assertTrue(blockSubjects.contains("minecraft:stone"), "the block registry ids are offered");
        assertTrue(suggestions("quest create personal entity_kill ").contains("minecraft:chicken"),
                "the entity registry ids are offered");

        run("quest create personal admin any 3 0 250 0 Ship it");

        assertEquals(List.of("Ship it"), suggestions("quest delete "), "delete suggests defined titles");
        assertEquals(List.of("alice", "bob"), suggestions("quest grant "), "grant suggests online players");
        assertEquals(List.of("Ship it"), suggestions("quest grant alice 1 "), "grant suggests titles");
    }

    @Test
    void anAdminEditsAQuestByItsQuotedTitleAndKeepsTheId() throws Exception {
        setUp();
        grant(PermissionNodes.QUEST_ADMIN);
        run("quest create personal block_break minecraft:stone 5 0 100 0 Kill five");
        UUID id = service.definitions().get(0).id();

        RecordingSource edited = run("quest edit \"Kill five\" target 12");
        assertEquals(List.of(text(Messages.QUEST_UPDATED, "Kill five")), edited.messages);
        assertEquals(12, service.definitions().get(0).target());
        assertEquals(id, service.definitions().get(0).id(), "an edit keeps the id, so progress survives");

        run("quest edit \"Kill five\" daily on");
        assertTrue(service.definitions().get(0).daily());
        run("quest edit \"Kill five\" active off");
        assertFalse(service.definitions().get(0).active());
    }

    @Test
    void deletingAQuestRemovesItFromTheView() throws Exception {
        setUp();
        grant(PermissionNodes.QUEST_ADMIN, PermissionNodes.QUEST_LIST);
        run("quest create personal admin any 1 0 10 0 Temporary");
        UUID questId = service.definitions().get(0).id();

        RecordingSource deleted = run("quest delete Temporary");
        assertEquals(List.of(text(Messages.QUEST_DELETED)), deleted.messages);
        assertTrue(service.definitions().isEmpty());

        RecordingSource listed = run("quest list");
        assertEquals(List.of(text(Messages.QUEST_LIST_EMPTY)), listed.messages);
    }

    @Test
    void aGuildQuestWithoutGpIsRefusedByTheRule() throws Exception {
        setUp();
        grant(PermissionNodes.QUEST_ADMIN);

        RecordingSource refused = run("quest create guild admin any 5 0 100 0 Raid");

        assertEquals(1, refused.messages.size());
        assertTrue(refused.messages.get(0).contains("GP"), refused.messages.get(0));
        assertTrue(service.definitions().isEmpty(), "a refused create stores nothing");
    }

    @Test
    void infoNamesTheObjectiveAndItemReward() throws Exception {
        setUp();
        grant(PermissionNodes.QUEST_INFO);
        QuestDefinition definition = QuestDefinition.personal(UUID.randomUUID(), "Bread run",
                new QuestObjective(QuestObjectiveKind.BLOCK_BREAK, "minecraft:wheat"), 4,
                QuestReward.personal(2, 5, List.of(new QuestItemReward("minecraft:bread", 3))), NOW);
        assertTrue(service.apply(new QuestRequest.Create(OWNER, definition)).join().changed());

        RecordingSource info = run("quest info");

        assertEquals(List.of(text(Messages.QUEST_INFO_HEADER, "Bread run", "personal"),
                text(Messages.QUEST_INFO_OBJECTIVE, "break minecraft:wheat", 4L),
                text(Messages.QUEST_INFO_PROGRESS, 0L, 4L),
                text(Messages.QUEST_INFO_REWARD, "2 PP, 5 Scrip, 3 x minecraft:bread")), info.messages);
    }

    @Test
    void aGuildQuestIsShownWithAHintWhenThePlayerHasNoGuild() throws Exception {
        setUp();
        grant(PermissionNodes.QUEST_ADMIN, PermissionNodes.QUEST_INFO);
        run("quest create guild admin any 5 10 100 0 Raid");

        RecordingSource info = run("quest info");

        assertEquals(List.of(text(Messages.QUEST_INFO_HEADER, "Raid", "guild"),
                text(Messages.QUEST_INFO_OBJECTIVE, "administrator grant", 5L),
                text(Messages.QUEST_INFO_REWARD, "10 GP, 100 Scrip shared"),
                text(Messages.QUEST_INFO_NO_GUILD)), info.messages);
    }

    // ---------------------------------------------------------------------------------------------------------

    private void setUp() {
        try {
            database = temp.resolve("economy.db");
            // Seed the wallet directly: currency durability is covered by its own suite, and this test is about the
            // command wiring. The quest payout below still goes through the real ledger path.
            try (Connection connection = SqliteDataSourceFactory.create(database).getConnection()) {
                CurrencySchema.apply(connection);
                GuildSchema.apply(connection);
                QuestSchema.apply(connection);
                try (PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO currency_wallets (player_uuid, balance) VALUES (?, ?)")) {
                    statement.setString(1, OWNER.toString());
                    statement.setLong(2, 1_000);
                    statement.executeUpdate();
                }
            }

            service = new QuestService(SqliteQuestRepository.open(database, Clock.fixed(NOW, ZoneOffset.UTC), worker));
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

        commands = new QuestCommands(() -> service, () -> null, source -> actor, source -> server);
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
