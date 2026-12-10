package com.dave.nusacore.core.economy;

import com.dave.nusacore.core.currency.CurrencyReason;
import com.dave.nusacore.core.currency.CurrencyRepository.ReasonTotal;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

/**
 * A read-only picture of the economy: how Scrip is spread across wallets and which reasons created or destroyed it
 * inside a window.
 *
 * <p>Distribution counts wallets with a positive balance only. A zero wallet has no money to describe and would
 * otherwise pull every average toward zero for accounts that registered but never played. Percentiles use the
 * nearest-rank method: for four wallets the median is the second smallest, not the average of the middle two, because
 * every figure here is an integer Scrip amount and an averaged median can show a number no wallet ever held.
 *
 * <p>Transfers are movement, not creation, so {@code TRANSFER_IN} and {@code TRANSFER_OUT} are left out of faucet and
 * sink. Everything else is read literally: escrow is a sink and its refund is a faucet, which nets to zero for a
 * cancelled contract and is exactly what happened.
 *
 * @param wallets positive balances counted
 * @param supply total Scrip across those wallets
 * @param mean supply divided by {@code wallets}, floored
 * @param median nearest-rank 50th percentile
 * @param p25 nearest-rank 25th percentile
 * @param p90 nearest-rank 90th percentile
 * @param topTenSharePercent share of the supply held by the richest tenth, at least one wallet, rounded
 * @param faucet Scrip created in the window, transfers excluded
 * @param sink Scrip destroyed in the window, transfers excluded, reported as a positive number
 * @param faucetByReason positive totals per reason
 * @param sinkByReason destroyed Scrip per reason, each stored as a positive number
 */
public record EconomyReport(
        int wallets,
        long supply,
        long mean,
        long median,
        long p25,
        long p90,
        int topTenSharePercent,
        long faucet,
        long sink,
        Map<String, Long> faucetByReason,
        Map<String, Long> sinkByReason) {

    public EconomyReport {
        faucetByReason = Map.copyOf(faucetByReason);
        sinkByReason = Map.copyOf(sinkByReason);
        if (wallets < 0 || supply < 0 || faucet < 0 || sink < 0) {
            throw new IllegalArgumentException("negative economy total");
        }
    }

    /** Builds the report from the wallet cache and the ledger totals of one window. */
    public static EconomyReport of(Map<UUID, Long> balances, List<ReasonTotal> reasons) {
        long[] sorted = balances.values().stream()
                .filter(value -> value != null && value > 0)
                .mapToLong(Long::longValue)
                .sorted()
                .toArray();
        long supply = 0;
        for (long value : sorted) supply += value;
        int wallets = sorted.length;
        long mean = wallets == 0 ? 0 : supply / wallets;

        Map<String, Long> faucetByReason = new TreeMap<>();
        Map<String, Long> sinkByReason = new TreeMap<>();
        long faucet = 0;
        long sink = 0;
        for (ReasonTotal reason : reasons) {
            if (isTransfer(reason.reason())) continue;
            if (reason.total() > 0) {
                faucet += reason.total();
                faucetByReason.merge(reason.reason(), reason.total(), Long::sum);
            } else if (reason.total() < 0) {
                sink += -reason.total();
                sinkByReason.merge(reason.reason(), -reason.total(), Long::sum);
            }
        }
        return new EconomyReport(wallets, supply, mean, percentile(sorted, 0.50), percentile(sorted, 0.25),
                percentile(sorted, 0.90), topTenShare(sorted, supply), faucet, sink, faucetByReason, sinkByReason);
    }

    /** Nearest-rank percentile over a sorted array. An empty array has no rank and answers zero. */
    static long percentile(long[] sorted, double fraction) {
        if (sorted.length == 0) return 0;
        int rank = (int) Math.ceil(fraction * sorted.length) - 1;
        return sorted[Math.max(0, Math.min(sorted.length - 1, rank))];
    }

    /** The richest tenth's share of the supply, counting at least one wallet, rounded to the nearest percent. */
    static int topTenShare(long[] sorted, long supply) {
        if (supply <= 0 || sorted.length == 0) return 0;
        int count = Math.max(1, (int) Math.ceil(sorted.length * 0.10));
        long top = 0;
        for (int index = sorted.length - count; index < sorted.length; index++) top += sorted[index];
        return (int) ((top * 100 + supply / 2) / supply);
    }

    public Optional<Map.Entry<String, Long>> largestFaucet() {
        return largest(faucetByReason);
    }

    public Optional<Map.Entry<String, Long>> largestSink() {
        return largest(sinkByReason);
    }

    private static Optional<Map.Entry<String, Long>> largest(Map<String, Long> reasons) {
        return reasons.entrySet().stream().max(Map.Entry.comparingByValue());
    }

    private static boolean isTransfer(String reason) {
        return CurrencyReason.TRANSFER_IN.name().equals(reason) || CurrencyReason.TRANSFER_OUT.name().equals(reason);
    }
}