package com.dave.nusacore.core.quest;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class QuestTrackerTest {
    private static final Instant NOW = Instant.parse("2026-12-09T12:00:00Z");

    @Test
    void dailyComesFirstThenContractsThenTheNearestOrdinaryQuest() {
        var daily = definition("Harian batu", QuestObjectiveKind.BLOCK_BREAK, 10, true);
        var contract = QuestDefinition.contract(UUID.randomUUID(), UUID.randomUUID(), "Antar barang",
                new QuestObjective(QuestObjectiveKind.ITEM_PICKUP, "minecraft:apple"), 10, 100, NOW);
        var near = definition("Hampir selesai", QuestObjectiveKind.ENTITY_KILL, 10, false);
        var far = definition("Baru mulai", QuestObjectiveKind.BLOCK_PLACE, 400, false);

        var picked = QuestTracker.select(List.of(
                new QuestTracker.Candidate(far, 1, false, false),
                new QuestTracker.Candidate(near, 9, false, false),
                new QuestTracker.Candidate(contract, 2, false, true),
                new QuestTracker.Candidate(daily, 1, false, false)), 3);

        assertEquals(List.of("Harian batu", "Antar barang", "Hampir selesai"),
                picked.stream().map(QuestTracker.Tracked::title).toList());
    }

    @Test
    void aCompletedQuestIsNotTrackedAndTheListIsCapped() {
        var done = definition("Selesai", QuestObjectiveKind.BLOCK_BREAK, 5, false);
        var one = definition("Satu", QuestObjectiveKind.BLOCK_BREAK, 20, false);
        var two = definition("Dua", QuestObjectiveKind.BLOCK_BREAK, 20, false);
        var three = definition("Tiga", QuestObjectiveKind.BLOCK_BREAK, 20, false);

        var picked = QuestTracker.select(List.of(
                new QuestTracker.Candidate(done, 5, false, false),
                new QuestTracker.Candidate(one, 1, false, false),
                new QuestTracker.Candidate(two, 2, false, false),
                new QuestTracker.Candidate(three, 3, false, false)), 2);

        assertEquals(2, picked.size());
        assertEquals(List.of("Tiga", "Dua"), picked.stream().map(QuestTracker.Tracked::title).toList());
    }

    @Test
    void progressIsCappedAtTheTargetAndZeroLimitMeansNothing() {
        QuestTracker.Tracked tracked = new QuestTracker.Tracked("Batu", 12, 10,
                QuestObjectiveKind.BLOCK_BREAK, false, false, false);
        assertEquals(100, tracked.percent());
        assertTrue(QuestTracker.select(List.of(new QuestTracker.Candidate(
                definition("Batu", QuestObjectiveKind.BLOCK_BREAK, 10, false), 1, false, false)), 0)
                .isEmpty());
    }

    private static QuestDefinition definition(String title, QuestObjectiveKind kind, long target, boolean daily) {
        return new QuestDefinition(UUID.randomUUID(), QuestScope.PERSONAL, title,
                new QuestObjective(kind, "minecraft:stone"), target, new QuestReward(1, 0, List.of(), false), 0,
                true, daily, NOW);
    }
}