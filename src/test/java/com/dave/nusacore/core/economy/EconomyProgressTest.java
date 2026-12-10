package com.dave.nusacore.core.economy;

import com.dave.nusacore.core.currency.CurrencyRepository.PlayerDay;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class EconomyProgressTest {
    private static final UUID ALICE = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID BOB = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final long HOUR = 20L * 60 * 60;

    @Test
    void incomePerHourUsesThePlaytimeBetweenTheFirstAndLastSnapshot() {
        EconomyProgress progress = EconomyProgress.of(List.of(
                new PlayerDay("2026-12-08", ALICE, 100, 0),
                new PlayerDay("2026-12-09", ALICE, 300, HOUR),
                new PlayerDay("2026-12-08", BOB, 500, 0),
                new PlayerDay("2026-12-09", BOB, 400, HOUR * 2)));

        assertEquals(2, progress.players());
        assertEquals(2, progress.active());
        assertEquals(1, progress.losing(), "Bob ended the window with less Scrip than he started");
        assertEquals(200, progress.p90PerHour());
        assertEquals(-50, progress.medianPerHour(), "nearest rank picks the lower of the two figures");
    }

    @Test
    void oneSnapshotIsAPlayerWithoutARate() {
        EconomyProgress progress = EconomyProgress.of(List.of(new PlayerDay("2026-12-09", ALICE, 100, HOUR)));
        assertEquals(1, progress.players());
        assertEquals(0, progress.active());
        assertEquals(0, progress.medianPerHour());
    }

    @Test
    void lessThanAnHourIsNotEnoughToDivide() {
        EconomyProgress progress = EconomyProgress.of(List.of(
                new PlayerDay("2026-12-08", ALICE, 100, 0),
                new PlayerDay("2026-12-09", ALICE, 900, HOUR - 1)));
        assertEquals(0, progress.active(), "under an hour the rate would be noise, not progress");
    }

    @Test
    void aPlayerWhoDidNotPlayIsSkippedEvenWithTwoSnapshots() {
        EconomyProgress progress = EconomyProgress.of(List.of(
                new PlayerDay("2026-12-08", ALICE, 100, HOUR),
                new PlayerDay("2026-12-09", ALICE, 500, HOUR)));
        assertEquals(1, progress.players());
        assertEquals(0, progress.active(), "a balance change with no playtime is not an income rate");
    }

    @Test
    void anEmptyWindowIsZeroes() {
        EconomyProgress progress = EconomyProgress.of(List.of());
        assertEquals(0, progress.players());
        assertEquals(0, progress.active());
        assertEquals(0, progress.losing());
    }
}