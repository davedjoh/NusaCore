package com.dave.nusacore.core.economy;

import com.dave.nusacore.core.currency.CurrencyReason;
import com.dave.nusacore.core.currency.CurrencyRepository.ReasonTotal;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class EconomyReportTest {
    private static final UUID ALICE = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID BOB = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID CAROL = UUID.fromString("33333333-3333-3333-3333-333333333333");

    @Test
    void balancesAreSummarisedByNearestRankAndTheRichestTenth() {
        EconomyReport report = EconomyReport.of(Map.of(ALICE, 100L, BOB, 0L, CAROL, 50L), List.of());

        assertEquals(2, report.wallets(), "a zero wallet is not counted");
        assertEquals(150, report.supply());
        assertEquals(75, report.mean());
        assertEquals(50, report.median(), "nearest rank picks the lower middle wallet");
        assertEquals(50, report.p25());
        assertEquals(100, report.p90());
        assertEquals(67, report.topTenSharePercent(), "one of two wallets is exactly half; rounded 67");
        assertEquals(0, report.faucet());
        assertEquals(0, report.sink());
    }

    @Test
    void anEvenCountMedianIsAWalletThatActuallyExists() {
        EconomyReport report = EconomyReport.of(Map.of(ALICE, 40L, BOB, 10L, CAROL, 30L), List.of());
        assertEquals(30, report.median(), "nearest rank picks the middle wallet, not an average of two");
    }

    @Test
    void anEmptyEconomyAnswersZerosAndNoLargestReason() {
        EconomyReport report = EconomyReport.of(Map.of(), List.of());

        assertEquals(0, report.wallets());
        assertEquals(0, report.supply());
        assertEquals(0, report.median());
        assertEquals(0, report.topTenSharePercent());
        assertTrue(report.largestFaucet().isEmpty());
        assertTrue(report.largestSink().isEmpty());
    }

    @Test
    void sourceAndSinkAreReadLiterallyAndTransfersAreNotCreation() {
        EconomyReport report = EconomyReport.of(Map.of(ALICE, 500L), List.of(
                new ReasonTotal(CurrencyReason.SHOP_SALE.name(), 300),
                new ReasonTotal(CurrencyReason.QUEST_ESCROW_REFUND.name(), 100),
                new ReasonTotal(CurrencyReason.QUEST_ESCROW.name(), -100),
                new ReasonTotal(CurrencyReason.TAX_CLAIM.name(), -40),
                new ReasonTotal(CurrencyReason.SHOP_SALE.name(), 20),
                new ReasonTotal(CurrencyReason.TRANSFER_IN.name(), 900),
                new ReasonTotal(CurrencyReason.TRANSFER_OUT.name(), -900)));

        assertEquals(420, report.faucet(), "a refund is a source; transfers create nothing");
        assertEquals(140, report.sink());
        assertEquals(Map.of(CurrencyReason.SHOP_SALE.name(), 320L,
                CurrencyReason.QUEST_ESCROW_REFUND.name(), 100L), report.faucetByReason());
        assertEquals(Map.of(CurrencyReason.QUEST_ESCROW.name(), 100L,
                CurrencyReason.TAX_CLAIM.name(), 40L), report.sinkByReason());
        assertEquals(CurrencyReason.SHOP_SALE.name(), report.largestFaucet().orElseThrow().getKey());
        assertEquals(CurrencyReason.QUEST_ESCROW.name(), report.largestSink().orElseThrow().getKey());
    }

    @Test
    void oneWalletIsAlwaysTheRichestTenth() {
        long[] sorted = {10, 20, 30};
        assertEquals(50, EconomyReport.topTenShare(sorted, 60),
                "one wallet of three is the whole richest tenth, so it holds its own share only");
    }
}