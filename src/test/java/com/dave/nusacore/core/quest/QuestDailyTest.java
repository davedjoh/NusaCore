package com.dave.nusacore.core.quest;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A daily quest counts in the UTC day, and its progress never leaks from one day into the next. */
class QuestDailyTest {
    private static final Instant DAY_ONE = Instant.parse("2026-11-24T10:00:00Z");
    private static final Instant DAY_TWO = Instant.parse("2026-11-25T10:00:00Z");

    private static QuestDefinition quest(boolean daily) {
        return new QuestDefinition(UUID.randomUUID(), QuestScope.PERSONAL, "Panen pagi",
                QuestObjective.any(QuestObjectiveKind.BLOCK_BREAK), 32, QuestReward.personal(1, 10, List.of()),
                0, true, daily, DAY_ONE);
    }

    @Test
    void aDailyQuestUsesTheUtcDayAsItsCycle() {
        QuestDefinition daily = quest(true);

        int first = daily.cycleAt(DAY_ONE);
        int second = daily.cycleAt(DAY_TWO);

        assertEquals(DAY_ONE.getEpochSecond() / 86_400L, first);
        assertEquals(first + 1, second);
    }

    @Test
    void anOrdinaryQuestAlwaysUsesCycleOne() {
        assertEquals(1, quest(false).cycleAt(DAY_ONE));
        assertEquals(1, quest(false).cycleAt(DAY_TWO));
    }

    @Test
    void progressIsKeptPerCycleSoYesterdayCannotCompleteToday() {
        QuestDefinition daily = quest(true);
        UUID owner = UUID.randomUUID();
        int first = daily.cycleAt(DAY_ONE);
        int second = daily.cycleAt(DAY_TWO);

        QuestProgress yesterday = new QuestProgress(daily.id(), owner, first, 32, DAY_ONE, DAY_ONE);
        QuestState state = QuestState.of(List.of(daily), List.of(yesterday), Map.of(), Map.of(), Map.of());

        assertTrue(state.progress(daily.id(), owner, first).rewarded(), "yesterday stays complete and paid");
        assertEquals(0, state.progress(daily.id(), owner, second).progress(), "today starts from zero");
    }
}
