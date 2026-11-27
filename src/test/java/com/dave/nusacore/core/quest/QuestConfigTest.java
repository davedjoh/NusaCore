package com.dave.nusacore.core.quest;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The quest config document.
 *
 * <p>The important properties are negative: a malformed entry is disabled on its own rather than taking the file or
 * the server down, and a key always addresses the same quest id so a restart is an update, not a duplicate.
 */
class QuestConfigTest {
    private static final Instant NOW = Instant.parse("2026-06-01T10:00:00Z");

    @Test
    void oneEntryOfEachKindLoads() {
        QuestConfig config = QuestConfig.parse("""
                {
                  "quests": [
                    {
                      "key": "mine",
                      "scope": "personal",
                      "title": "Stone Breaker",
                      "objective": {"kind": "block_break", "subject": "minecraft:stone"},
                      "target": 32,
                      "reward": {"points": 10, "scrip": 50}
                    },
                    {
                      "key": "hunt",
                      "scope": "PERSONAL",
                      "title": "Night Watch",
                      "objective": {"kind": "ENTITY_KILL", "subject": "minecraft:zombie"},
                      "target": 5,
                      "reward": {"scrip": 75}
                    },
                    {
                      "key": "welcome",
                      "scope": "personal",
                      "title": "Settle In",
                      "objective": {"kind": "admin"},
                      "target": 1,
                      "reward": {"points": 5}
                    }
                  ]
                }
                """, NOW);

        assertEquals(List.of(), config.rejected());
        assertEquals(3, config.quests().size());

        QuestDefinition mine = config.quests().get(0);
        assertEquals("Stone Breaker", mine.title());
        assertEquals(QuestScope.PERSONAL, mine.scope());
        assertEquals(QuestObjectiveKind.BLOCK_BREAK, mine.objective().kind());
        assertEquals("minecraft:stone", mine.objective().subject());
        assertEquals(32, mine.target());
        assertEquals(10, mine.reward().points());
        assertEquals(50, mine.reward().scrip());
        assertEquals(NOW, mine.createdAt());
        assertTrue(mine.active());

        QuestDefinition welcome = config.quests().get(2);
        assertEquals(QuestObjectiveKind.ADMIN, welcome.objective().kind());
        assertTrue(welcome.objective().anySubject());
    }

    @Test
    void aMalformedEntryIsDisabledAndTheRestStillLoad() {
        QuestConfig config = QuestConfig.parse("""
                {
                  "quests": [
                    {"key": "broken", "scope": "personal", "target": 5, "reward": {"scrip": 1}},
                    {"key": "good", "scope": "personal", "title": "Good quest",
                     "objective": {"kind": "admin"}, "target": 1, "reward": {"scrip": 1}}
                  ]
                }
                """, NOW);

        assertEquals(1, config.quests().size());
        assertEquals("Good quest", config.quests().get(0).title());
        assertEquals(1, config.rejected().size());
        assertTrue(config.rejected().get(0).contains("entry 1"), config.rejected().get(0));
        assertTrue(config.rejected().get(0).contains("key 'broken'"), config.rejected().get(0));
        assertTrue(config.rejected().get(0).contains("title"), config.rejected().get(0));
    }

    @Test
    void aDuplicateKeyDisablesOnlyTheSecondEntry() {
        QuestConfig config = QuestConfig.parse("""
                {
                  "quests": [
                    {"key": "same", "scope": "personal", "title": "First",
                     "objective": {"kind": "admin"}, "target": 1, "reward": {"scrip": 1}},
                    {"key": "same", "scope": "personal", "title": "Second",
                     "objective": {"kind": "admin"}, "target": 1, "reward": {"scrip": 1}}
                  ]
                }
                """, NOW);

        assertEquals(1, config.quests().size());
        assertEquals("First", config.quests().get(0).title());
        assertEquals(1, config.rejected().size());
        assertTrue(config.rejected().get(0).contains("duplicate key same"), config.rejected().get(0));
    }

    @Test
    void aGuildQuestWithoutGpIsDisabled() {
        QuestConfig config = QuestConfig.parse("""
                {
                  "quests": [
                    {"key": "raid", "scope": "guild", "title": "Raid",
                     "objective": {"kind": "entity_kill"}, "target": 5, "reward": {"scrip": 100}}
                  ]
                }
                """, NOW);

        assertTrue(config.quests().isEmpty());
        assertEquals(1, config.rejected().size());
        assertTrue(config.rejected().get(0).contains("GP"), config.rejected().get(0));
    }

    @Test
    void aQuestWithNoRewardIsDisabled() {
        QuestConfig config = QuestConfig.parse("""
                {
                  "quests": [
                    {"key": "empty", "scope": "personal", "title": "Nothing",
                     "objective": {"kind": "admin"}, "target": 1}
                  ]
                }
                """, NOW);

        assertTrue(config.quests().isEmpty());
        assertEquals(1, config.rejected().size());
        assertTrue(config.rejected().get(0).contains("reward something"), config.rejected().get(0));
    }

    @Test
    void aNonWholeTargetIsDisabledRatherThanTruncated() {
        QuestConfig config = QuestConfig.parse("""
                {"quests": [{"key": "x", "scope": "personal", "title": "Fraction",
                  "objective": {"kind": "admin"}, "target": 1.5, "reward": {"scrip": 1}}]}
                """, NOW);

        assertTrue(config.quests().isEmpty());
        assertTrue(config.rejected().get(0).contains("whole number"), config.rejected().get(0));
    }

    @Test
    void anEmptyQuestArrayIsValidAndEmpty() {
        QuestConfig config = QuestConfig.parse("{\"quests\": []}", NOW);

        assertTrue(config.quests().isEmpty());
        assertEquals(List.of(), config.rejected());
    }

    @Test
    void aFileWithoutAQuestArrayIsRejected() {
        QuestConfig config = QuestConfig.parse("{}", NOW);

        assertTrue(config.quests().isEmpty());
        assertEquals(1, config.rejected().size());
        assertTrue(config.rejected().get(0).contains("quests array"), config.rejected().get(0));
    }

    @Test
    void aBrokenDocumentIsRejectedRatherThanThrown() {
        QuestConfig config = QuestConfig.parse("{not json", NOW);

        assertTrue(config.quests().isEmpty());
        assertEquals(1, config.rejected().size());
        assertTrue(config.rejected().get(0).contains("not valid JSON"), config.rejected().get(0));
    }

    @Test
    void itemRewardsAndShareItemsAreRead() {
        QuestConfig config = QuestConfig.parse("""
                {
                  "quests": [
                    {"key": "raid", "scope": "guild", "title": "Raid",
                     "objective": {"kind": "entity_kill", "subject": "minecraft:zombie"},
                     "target": 5,
                     "reward": {"points": 40, "scrip": 300, "shareItems": true,
                       "items": [{"item": "minecraft:diamond", "count": 2}]},
                     "minContribution": 3}
                  ]
                }
                """, NOW);

        assertEquals(List.of(), config.rejected());
        QuestDefinition definition = config.quests().get(0);
        assertEquals(40, definition.reward().points());
        assertEquals(300, definition.reward().scrip());
        assertTrue(definition.reward().shareItems());
        assertEquals(1, definition.reward().items().size());
        assertEquals("minecraft:diamond", definition.reward().items().get(0).itemId());
        assertEquals(2, definition.reward().items().get(0).count());
        assertEquals(3, definition.minContribution());
    }

    @Test
    void theIdIsDerivedFromTheKeyAndIsStable() {
        UUID first = QuestConfig.definitionId("starter-stone");
        UUID second = QuestConfig.definitionId("starter-stone");
        UUID other = QuestConfig.definitionId("starter-zombie");

        assertEquals(first, second, "the same key must always address the same quest");
        assertNotEquals(first, other);
        assertThrows(IllegalArgumentException.class, () -> QuestConfig.definitionId(""));
    }

    @Test
    void anInactiveEntryIsStoredButNotCounted() {
        QuestConfig config = QuestConfig.parse("""
                {"quests": [{"key": "later", "scope": "personal", "title": "Later",
                  "objective": {"kind": "admin"}, "target": 1, "reward": {"scrip": 1}, "active": false}]}
                """, NOW);

        assertEquals(1, config.quests().size());
        assertFalse(config.quests().get(0).active());
    }
}
