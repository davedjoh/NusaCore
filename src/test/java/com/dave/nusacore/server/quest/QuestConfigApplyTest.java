package com.dave.nusacore.server.quest;

import com.dave.nusacore.core.quest.QuestConfig;
import com.dave.nusacore.core.quest.QuestDefinition;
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

import net.minecraft.server.MinecraftServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Applying {@code config/nusacore-quests.json} through the real service and the real SQLite repository.
 *
 * <p>These tests are the evidence for the loader's contract: a restart is an update rather than a duplicate, the file
 * only owns the entries it names, and an admin-created quest is never deleted.
 */
class QuestConfigApplyTest {
    private static final Instant NOW = Instant.parse("2026-06-01T10:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final UUID OWNER = UUID.fromString("11111111-1111-1111-1111-111111111111");

    @TempDir
    Path temp;

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private QuestService service;

    @BeforeAll
    static void bootstrap() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @AfterEach
    void tearDown() {
        if (service != null) {
            service.close();
        }
        worker.shutdownNow();
    }

    @Test
    void applyingTheSameFileTwiceDoesNotDuplicate() {
        setUp();
        QuestConfig config = QuestConfig.parse("""
                {"quests": [
                  {"key": "one", "scope": "personal", "title": "One",
                   "objective": {"kind": "admin"}, "target": 1, "reward": {"scrip": 1}},
                  {"key": "two", "scope": "personal", "title": "Two",
                   "objective": {"kind": "admin"}, "target": 1, "reward": {"scrip": 1}}
                ]}
                """, NOW);

        assertEquals(2, QuestConfigLoader.apply(service, config.quests()).join());
        assertEquals(2, QuestConfigLoader.apply(service, config.quests()).join());

        assertEquals(2, service.definitions().size(), "a restart must not add a second copy");
        assertEquals(QuestConfig.definitionId("one"), service.definitions().stream()
                .filter(definition -> definition.title().equals("One")).findFirst().orElseThrow().id());
    }

    @Test
    void anAdminCreatedQuestSurvivesTheFile() {
        setUp();
        QuestDefinition adminMade = QuestDefinition.personal(UUID.randomUUID(), "Admin made",
                new QuestObjective(QuestObjectiveKind.ADMIN, ""), 1,
                QuestReward.personal(0, 5, List.of()), NOW);
        assertTrue(service.apply(new QuestRequest.Create(OWNER, adminMade)).join().changed());

        QuestConfig config = QuestConfig.parse("""
                {"quests": [{"key": "shipped", "scope": "personal", "title": "Shipped",
                  "objective": {"kind": "admin"}, "target": 1, "reward": {"scrip": 1}}]}
                """, NOW);
        QuestConfigLoader.apply(service, config.quests()).join();

        assertEquals(2, service.definitions().size());
        assertTrue(service.definition(adminMade.id()).isPresent(), "the loader never deletes a quest it did not name");
    }

    @Test
    void anEditedEntryUpdatesTheSameStoredQuest() {
        setUp();
        QuestConfig first = QuestConfig.parse("""
                {"quests": [{"key": "mine", "scope": "personal", "title": "Stone Breaker",
                  "objective": {"kind": "block_break", "subject": "minecraft:stone"},
                  "target": 5, "reward": {"scrip": 10}}]}
                """, NOW);
        QuestConfigLoader.apply(service, first.quests()).join();
        UUID id = service.definitions().get(0).id();

        QuestConfig edited = QuestConfig.parse("""
                {"quests": [{"key": "mine", "scope": "personal", "title": "Stone Breaker",
                  "objective": {"kind": "block_break", "subject": "minecraft:stone"},
                  "target": 9, "reward": {"scrip": 10}}]}
                """, NOW);
        QuestConfigLoader.apply(service, edited.quests()).join();

        assertEquals(1, service.definitions().size());
        assertEquals(9, service.definition(id).orElseThrow().target(), "the same key edits the same row");
    }

    @Test
    void aMissingFileLeavesTheDatabaseAlone() {
        setUp();
        QuestConfig config = QuestConfig.parse("""
                {"quests": [{"key": "kept", "scope": "personal", "title": "Kept",
                  "objective": {"kind": "admin"}, "target": 1, "reward": {"scrip": 1}}]}
                """, NOW);
        QuestConfigLoader.apply(service, config.quests()).join();

        MinecraftServer server = mock(MinecraftServer.class);
        when(server.getFile(QuestConfigLoader.FILE_NAME)).thenReturn(temp.resolve("absent.json"));

        QuestConfigLoader.load(server, service);

        assertEquals(1, service.definitions().size(), "an absent file ships nothing and deletes nothing");
    }

    private void setUp() {
        try {
            Path database = temp.resolve("economy.db");
            try (Connection connection = SqliteDataSourceFactory.create(database).getConnection()) {
                CurrencySchema.apply(connection);
                GuildSchema.apply(connection);
                QuestSchema.apply(connection);
            }
            service = new QuestService(SqliteQuestRepository.open(database, CLOCK, worker));
            assertTrue(service.load().join().ok());
            assertTrue(service.ready());
        } catch (Exception failure) {
            throw new AssertionError(failure);
        }
    }
}
