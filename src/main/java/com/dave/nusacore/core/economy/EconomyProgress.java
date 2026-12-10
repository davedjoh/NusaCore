package com.dave.nusacore.core.economy;

import com.dave.nusacore.core.currency.CurrencyRepository.PlayerDay;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Progress between daily snapshots: how much Scrip a player gained for each hour they actually played.
 *
 * <p>A player needs at least two snapshots and at least one hour of playtime between them before a rate is counted.
 * Below an hour the division amplifies noise into a figure that looks precise and means nothing. Playtime is the
 * vanilla lifetime counter, so the difference between the first and last snapshot is playtime inside the window.
 *
 * <p>The rate uses the first and last snapshot in the window rather than summing day-to-day changes, because a day
 * without a snapshot means the player never connected, not that they earned nothing.
 *
 * @param players distinct players with a snapshot in the window
 * @param active players with at least an hour of playtime and two snapshots
 * @param medianPerHour nearest-rank median of Scrip per played hour among active players
 * @param p90PerHour nearest-rank 90th percentile of the same figures
 * @param losing active players whose balance fell while they played
 */
public record EconomyProgress(int players, int active, long medianPerHour, long p90PerHour, int losing) {
    private static final long TICKS_PER_HOUR = 20L * 60L * 60L;

    public EconomyProgress {
        if (players < 0 || active < 0 || losing < 0) throw new IllegalArgumentException("negative count");
    }

    public static EconomyProgress of(List<PlayerDay> rows) {
        Map<UUID, List<PlayerDay>> byPlayer = new LinkedHashMap<>();
        for (PlayerDay row : rows) {
            byPlayer.computeIfAbsent(row.playerId(), ignored -> new ArrayList<>()).add(row);
        }
        List<Long> rates = new ArrayList<>();
        int losing = 0;
        for (List<PlayerDay> days : byPlayer.values()) {
            days.sort(Comparator.comparing(PlayerDay::day));
            if (days.size() < 2) continue;
            PlayerDay first = days.getFirst();
            PlayerDay last = days.getLast();
            long ticks = last.playTicks() - first.playTicks();
            if (ticks < TICKS_PER_HOUR) continue;
            long delta = last.balance() - first.balance();
            long perHour = Math.round((double) delta * TICKS_PER_HOUR / ticks);
            rates.add(perHour);
            if (perHour < 0) losing++;
        }
        rates.sort(Long::compareTo);
        return new EconomyProgress(byPlayer.size(), rates.size(), percentile(rates, 0.50), percentile(rates, 0.90),
                losing);
    }

    /** Nearest-rank percentile over a sorted list; an empty list answers zero. */
    static long percentile(List<Long> sorted, double fraction) {
        if (sorted.isEmpty()) return 0;
        int rank = (int) Math.ceil(fraction * sorted.size()) - 1;
        return sorted.get(Math.max(0, Math.min(sorted.size() - 1, rank)));
    }
}