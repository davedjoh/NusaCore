package com.dave.nusacore.core.message;

import com.dave.nusacore.core.quest.QuestDefinition;
import com.dave.nusacore.core.quest.QuestItemReward;
import com.dave.nusacore.core.quest.QuestObjective;
import com.dave.nusacore.core.quest.QuestObjectiveKind;
import com.dave.nusacore.core.quest.QuestReward;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The words a player sees for a quest.
 *
 * <p>The completion line is the only place that says what a quest paid, so the personal and guild shapes are asserted
 * separately: a guild quest's GP belongs to the guild, while its Scrip and shared items are split among contributors.
 */
class QuestTextTest {
    private static final Instant NOW = Instant.parse("2026-06-01T10:00:00Z");

    @Test
    void aPersonalCompletionNamesWhatThePlayerReceived() {
        QuestDefinition definition = QuestDefinition.personal(UUID.randomUUID(), "Stone Breaker",
                new QuestObjective(QuestObjectiveKind.BLOCK_BREAK, "minecraft:stone"), 32,
                QuestReward.personal(10, 50, List.of(new QuestItemReward("minecraft:bread", 3))), NOW);

        assertEquals("Completed Stone Breaker. Reward: 10 PP, 50 Scrip, 3 x minecraft:bread.",
                QuestText.completed(definition).getString());
    }

    @Test
    void aGuildCompletionSeparatesGpFromTheSharedBonus() {
        QuestDefinition definition = new QuestDefinition(UUID.randomUUID(),
                com.dave.nusacore.core.quest.QuestScope.GUILD, "Raid the keep",
                new QuestObjective(QuestObjectiveKind.ENTITY_KILL, "minecraft:zombie"), 10,
                QuestReward.guild(40, 300, List.of(new QuestItemReward("minecraft:diamond", 2)), true),
                1, true, false, NOW);

        assertEquals("Completed Raid the keep. Reward: 40 GP, 300 Scrip shared, 2 x minecraft:diamond shared.",
                QuestText.completed(definition).getString());
    }

    @Test
    void aNonSharedGuildItemIsGivenToEachContributor() {
        QuestDefinition definition = new QuestDefinition(UUID.randomUUID(),
                com.dave.nusacore.core.quest.QuestScope.GUILD, "Raid the keep",
                new QuestObjective(QuestObjectiveKind.ENTITY_KILL, ""), 10,
                QuestReward.guild(40, 0, List.of(new QuestItemReward("minecraft:diamond", 1)), false),
                0, true, false, NOW);

        assertEquals("Completed Raid the keep. Reward: 40 GP, 1 x minecraft:diamond each.",
                QuestText.completed(definition).getString());
    }

    @Test
    void theObjectiveIsDescribedInWordsAndNamesTheSubject() {
        assertEquals("break any block",
                QuestText.objectiveSummary(QuestObjective.any(QuestObjectiveKind.BLOCK_BREAK)));
        assertEquals("break minecraft:stone",
                QuestText.objectiveSummary(new QuestObjective(QuestObjectiveKind.BLOCK_BREAK, "minecraft:stone")));
        assertEquals("kill any entity",
                QuestText.objectiveSummary(QuestObjective.any(QuestObjectiveKind.ENTITY_KILL)));
        assertEquals("kill minecraft:zombie",
                QuestText.objectiveSummary(new QuestObjective(QuestObjectiveKind.ENTITY_KILL, "minecraft:zombie")));
        assertEquals("administrator grant",
                QuestText.objectiveSummary(QuestObjective.any(QuestObjectiveKind.ADMIN)));
        assertEquals("place minecraft:oak_log",
                QuestText.objectiveSummary(new QuestObjective(QuestObjectiveKind.BLOCK_PLACE, "minecraft:oak_log")));
        assertEquals("craft any item",
                QuestText.objectiveSummary(QuestObjective.any(QuestObjectiveKind.ITEM_CRAFT)));
        assertEquals("pick up minecraft:apple",
                QuestText.objectiveSummary(new QuestObjective(QuestObjectiveKind.ITEM_PICKUP, "minecraft:apple")));
        assertEquals("use minecraft:bread",
                QuestText.objectiveSummary(new QuestObjective(QuestObjectiveKind.ITEM_CONSUME, "minecraft:bread")));
        assertEquals("breed minecraft:cow",
                QuestText.objectiveSummary(new QuestObjective(QuestObjectiveKind.ENTITY_BREED, "minecraft:cow")));
    }

    @Test
    void theListEntryCarriesTheObjectiveAndTheScope() {
        QuestDefinition definition = QuestDefinition.personal(UUID.randomUUID(), "Stone Breaker",
                new QuestObjective(QuestObjectiveKind.BLOCK_BREAK, "minecraft:stone"), 32,
                QuestReward.personal(0, 50, List.of()), NOW);

        assertEquals("Stone Breaker - break minecraft:stone x 32 (personal)",
                QuestText.listEntry(definition).getString());
    }

    @Test
    void theProgressLineIsTitleAndCount() {
        QuestDefinition definition = QuestDefinition.personal(UUID.randomUUID(), "Stone Breaker",
                new QuestObjective(QuestObjectiveKind.BLOCK_BREAK, ""), 32,
                QuestReward.personal(0, 50, List.of()), NOW);

        assertEquals("Stone Breaker: 12 / 32", QuestText.progress(definition, 12).getString());
    }
}
