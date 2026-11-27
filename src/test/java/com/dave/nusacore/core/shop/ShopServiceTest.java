package com.dave.nusacore.core.shop;

import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.storage.StorageFailure;
import com.dave.nusacore.core.storage.StorageResult;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The shop service over a stub repository: readiness, what a sale costs, and what a failure means.
 *
 * <p>The case that matters most is the last one. A sale that fails before the write is refundable; a sale that fails
 * during the write is not, because the Scrip may already be in the wallet. If those two were reported the same way, a
 * player would be paid twice or lose a stack, depending on which way the code guessed.
 */
class ShopServiceTest {
    private static final UUID SELLER = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private static final BulkPricing PRICING = new BulkPricing(16, 2, 40, 1);
    private static final ShopCatalog CATALOG = new ShopCatalog(Map.of("minecraft:wheat", 100L));

    /** A repository that answers however the test tells it to. */
    private static final class Stub implements ShopRepository {
        private final Map<PriceKey, PriceState> prices = new HashMap<>();
        private final List<SaleRecord> sales = new ArrayList<>();
        private CompletableFuture<StorageResult<ShopRepository.SaleOutcome>> next = null;
        private long balance;

        @Override public CompletableFuture<StorageResult<ShopSnapshot>> loadAll() {
            return CompletableFuture.completedFuture(StorageResult.success(new ShopSnapshot(prices, List.of())));
        }

        @Override public CompletableFuture<StorageResult<ShopRepository.SaleOutcome>> applySale(SaleRecord sale) {
            if (next != null) return next;
            sales.add(sale);
            balance += sale.amount();
            prices.put(new PriceKey(sale.playerId(), sale.itemId()),
                    new PriceState(sale.penaltyAfter(), sale.occurredAt()));
            return CompletableFuture.completedFuture(StorageResult.success(new SaleOutcome(true, balance)));
        }

        @Override public void close() { }
    }

    private static ShopService service(Stub repository) {
        ShopService service = new ShopService(repository, new ShopConfig.Configured(CATALOG, PRICING),
                Clock.fixed(NOW, ZoneOffset.UTC));
        service.load().join();
        return service;
    }

    @Test
    void anUnconfiguredShopRefusesAndSaysWhy() {
        ShopService service = new ShopService(new Stub(), Clock.fixed(NOW, ZoneOffset.UTC));
        service.load().join();

        ShopResult result = service.sell(SELLER, "minecraft:wheat", 16).join();

        assertFalse(result.ok());
        assertEquals(Messages.SHOP_NOT_CONFIGURED, result.messageKey());
        assertTrue(result.definite(), "nothing was written, so the items may go back");
    }

    @Test
    void aShopThatHasNotLoadedRefusesBeforeTouchingTheInventory() {
        Stub repository = new Stub();
        ShopService service = new ShopService(repository, new ShopConfig.Configured(CATALOG, PRICING),
                Clock.fixed(NOW, ZoneOffset.UTC));

        ShopResult result = service.sell(SELLER, "minecraft:wheat", 16).join();

        assertFalse(result.ok());
        assertEquals(Messages.SHOP_STORAGE_LOADING, result.messageKey());
        assertTrue(repository.sales.isEmpty(), "no sale was attempted");
    }

    @Test
    void anItemTheShopDoesNotBuyIsRefusedByTheServiceToo() {
        Stub repository = new Stub();
        ShopService service = service(repository);

        ShopResult result = service.sell(SELLER, "minecraft:diamond", 1).join();

        assertFalse(result.ok());
        assertEquals(Messages.SHOP_ITEM_NOT_BUYABLE, result.messageKey());
        assertTrue(repository.sales.isEmpty());
    }

    @Test
    void aSalePaysTheQuoteAndLeavesThePenaltyBehind() {
        Stub repository = new Stub();
        ShopService service = service(repository);

        ShopResult result = service.sell(SELLER, "minecraft:wheat", 32).join();

        assertTrue(result.ok());
        assertEquals(Messages.SHOP_SOLD, result.messageKey());
        assertEquals(1, repository.sales.size());
        ShopRepository.SaleRecord sale = repository.sales.get(0);
        assertEquals(32, sale.count());
        assertEquals(32, sale.penaltyAfter(), "16 units above the threshold at 2 points each");
        assertTrue(sale.amount() < 32L * 100L, "a bulk sale is not paid at full price");
        assertEquals(32, service.penaltyOf(SELLER, "minecraft:wheat", NOW));
    }

    @Test
    void theNextSaleStartsFromThePenaltyTheLastOneLeft() {
        Stub repository = new Stub();
        ShopService service = service(repository);
        service.sell(SELLER, "minecraft:wheat", 32).join();

        ShopResult second = service.sell(SELLER, "minecraft:wheat", 1).join();

        assertTrue(second.ok());
        assertEquals(68L, ((Number) second.arguments()[2]).longValue(), "one unit at 32% off 100");
    }

    @Test
    void aRefusedWriteIsReportedAsDefiniteSoTheItemsGoBack() {
        Stub repository = new Stub();
        ShopService service = service(repository);
        repository.next = CompletableFuture.completedFuture(
                StorageResult.failure(StorageFailure.FAILURE, "disk full"));

        ShopResult result = service.sell(SELLER, "minecraft:wheat", 16).join();

        assertFalse(result.ok());
        assertTrue(result.definite(), "the transaction did not commit, so the sale may be reversed");
        assertEquals(Messages.SHOP_STORAGE_ERROR, result.messageKey());
    }

    @Test
    void aWriteThatFailedMidwayIsReportedAsUnknown() {
        Stub repository = new Stub();
        ShopService service = service(repository);
        repository.next = CompletableFuture.failedFuture(new IllegalStateException("connection reset"));

        ShopResult result = service.sell(SELLER, "minecraft:wheat", 16).join();

        assertFalse(result.ok());
        assertFalse(result.definite(), "the Scrip may already be in the wallet, so the items must not be returned");
        assertEquals(Messages.SHOP_SALE_UNKNOWN, result.messageKey());
    }

    @Test
    void theBoxTotalAndTheSaleAgreeBecauseBothComeFromTheSameQuote() {
        Stub repository = new Stub();
        ShopService service = service(repository);

        SaleQuote preview = service.quote(SELLER, "minecraft:wheat", 32, NOW).orElseThrow();
        ShopResult sale = service.sell(SELLER, "minecraft:wheat", 32).join();

        assertTrue(sale.ok());
        assertEquals(preview.total(), ((Number) sale.arguments()[2]).longValue(),
                "the number under the box is the number the sale pays");
        assertEquals(preview.effectivePercent(), 100 * preview.total() / (preview.unitPrice() * 32));
    }

    @Test
    void aSaleOfOnlyWhatThePlayerChoseIsPricedForThatAmount() {
        Stub repository = new Stub();
        ShopService service = service(repository);

        ShopResult sixteen = service.sell(SELLER, "minecraft:wheat", 16).join();

        assertTrue(sixteen.ok());
        assertEquals(16, repository.sales.get(0).count());
        assertEquals(16L * 100L, ((Number) sixteen.arguments()[2]).longValue(),
                "at or below the threshold nothing is withheld");
        assertEquals(0, repository.sales.get(0).penaltyAfter());
    }

    @Test
    void aSaleWorthNothingIsRefusedInsteadOfTakingTheItems() {
        Stub repository = new Stub();
        ShopService service = new ShopService(repository, new ShopConfig.Configured(
                new ShopCatalog(Map.of("minecraft:wheat", 1L)), PRICING), Clock.fixed(NOW, ZoneOffset.UTC));
        service.load().join();
        // Drive the seller's penalty to the floor, where one unit of a one-Scrip item rounds to nothing.
        service.sell(SELLER, "minecraft:wheat", 64).join();

        ShopResult result = service.sell(SELLER, "minecraft:wheat", 1).join();

        assertFalse(result.ok());
        assertEquals(Messages.SHOP_TOO_SMALL, result.messageKey());
        assertTrue(result.definite(), "nothing was written, so nothing was taken");
        assertEquals(1, repository.sales.size(), "only the first sale was recorded");
    }

    @Test
    void closingTheShopMarksInFlightSalesUnknown() {
        Stub repository = new Stub();
        ShopService service = service(repository);
        CompletableFuture<StorageResult<ShopRepository.SaleOutcome>> inFlight = new CompletableFuture<>();
        repository.next = inFlight;

        CompletableFuture<ShopResult> pending = service.sell(SELLER, "minecraft:wheat", 16);
        service.close();

        assertTrue(pending.isDone(), "closing does not leave a caller waiting forever");
        assertFalse(pending.join().ok());
        assertFalse(pending.join().definite());
    }
}
