package com.dave.nusacore.core.storage.sqlite;

import com.dave.nusacore.core.shop.ShopRepository;
import com.dave.nusacore.core.storage.StorageResult;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The shop repository against a real SQLite file, sharing the economy database with the wallet.
 *
 * <p>These are the claims the design rests on: a sale credits the wallet and writes exactly one ledger row, the price
 * penalty is stored in the same transaction, a retried operation id pays nothing a second time, and the penalty
 * survives a reopen.
 */
class SqliteShopRepositoryTest {
    private static final UUID SELLER = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    @TempDir
    Path temp;

    private final List<AutoCloseable> opened = new ArrayList<>();

    private SqliteShopRepository repository() throws Exception {
        ExecutorService worker = Executors.newSingleThreadExecutor();
        SqliteShopRepository repository = SqliteShopRepository.open(temp.resolve("economy.db"), worker);
        opened.add(() -> { repository.close(); worker.shutdownNow(); });
        return repository;
    }

    private static ShopRepository.SaleRecord sale(UUID operationId, int count, long amount, int before, int after) {
        return new ShopRepository.SaleRecord(operationId, SELLER, "minecraft:wheat", count, amount, before, after, NOW);
    }

    @Test
    void aSaleCreditsTheWalletAndWritesOneLedgerRow() throws Exception {
        SqliteShopRepository repository = repository();
        UUID operation = UUID.randomUUID();

        StorageResult<ShopRepository.SaleOutcome> result = repository.applySale(sale(operation, 16, 1_600, 0, 0))
                .get();

        assertTrue(result.ok());
        assertTrue(result.valueOrNull().applied(), "a first sale is applied");
        assertEquals(1_600L, result.valueOrNull().balanceAfter());
        assertEquals(1_600L, wallet(repository));
        assertEquals(1, ledgerCount(repository));
        assertEquals("SHOP_SALE", ledgerReason(repository));
    }

    @Test
    void aRepeatedOperationIdDoesNotPayTwice() throws Exception {
        SqliteShopRepository repository = repository();
        UUID operation = UUID.randomUUID();

        assertEquals(1_600L, repository.applySale(sale(operation, 16, 1_600, 0, 0)).get().valueOrNull().balanceAfter());
        StorageResult<ShopRepository.SaleOutcome> replay = repository.applySale(sale(operation, 16, 1_600, 0, 0)).get();

        assertTrue(replay.ok());
        assertFalse(replay.valueOrNull().applied(), "the retry is a replay, not a second payment");
        assertEquals(1_600L, replay.valueOrNull().balanceAfter(), "the balance did not move");
        assertEquals(1_600L, wallet(repository));
        assertEquals(1, ledgerCount(repository));
    }

    @Test
    void thePricePenaltyIsStoredInTheSameTransactionAndSurvivesAReopen() throws Exception {
        SqliteShopRepository first = repository();
        first.applySale(sale(UUID.randomUUID(), 32, 2_700, 0, 32)).get();
        first.close();

        SqliteShopRepository second = repository();
        StorageResult<ShopRepository.ShopSnapshot> loaded = second.loadAll().get();

        assertTrue(loaded.ok());
        assertTrue(loaded.valueOrNull().complete());
        ShopRepository.PriceState state = loaded.valueOrNull().prices()
                .get(new ShopRepository.PriceKey(SELLER, "minecraft:wheat"));
        assertNotNull(state, "the penalty was written with the sale");
        assertEquals(32, state.penaltyPercent());
        assertEquals(NOW, state.raisedAt());
    }

    @Test
    void aSecondSaleRaisesTheStoredPenalty() throws Exception {
        SqliteShopRepository repository = repository();
        repository.applySale(sale(UUID.randomUUID(), 16, 1_600, 0, 0)).get();
        repository.applySale(sale(UUID.randomUUID(), 16, 1_568, 0, 32)).get();

        Map<ShopRepository.PriceKey, ShopRepository.PriceState> prices =
                repository.loadAll().get().valueOrNull().prices();
        assertEquals(32, prices.get(new ShopRepository.PriceKey(SELLER, "minecraft:wheat")).penaltyPercent());
        assertEquals(3_168L, wallet(repository), "both sales are credited");
        assertEquals(2, ledgerCount(repository));
    }

    @Test
    void thePenaltyIsPerSellerAndPerItem() throws Exception {
        SqliteShopRepository repository = repository();
        UUID other = UUID.fromString("22222222-2222-2222-2222-222222222222");
        repository.applySale(sale(UUID.randomUUID(), 64, 4_000, 0, 60)).get();
        repository.applySale(new ShopRepository.SaleRecord(UUID.randomUUID(), other, "minecraft:oak_log", 16, 1_600,
                0, 0, NOW)).get();

        Map<ShopRepository.PriceKey, ShopRepository.PriceState> prices =
                repository.loadAll().get().valueOrNull().prices();
        assertEquals(2, prices.size(), "one row per (player, item)");
        assertEquals(60, prices.get(new ShopRepository.PriceKey(SELLER, "minecraft:wheat")).penaltyPercent());
        assertEquals(0, prices.get(new ShopRepository.PriceKey(other, "minecraft:oak_log")).penaltyPercent());
        assertNull(prices.get(new ShopRepository.PriceKey(SELLER, "minecraft:oak_log")),
                "another item does not inherit the penalty");
    }

    @Test
    void theSchemaRefusesAPenaltyAboveTheFloor() throws Exception {
        SqliteShopRepository repository = repository();
        // The service never asks for more than 60 points, and the database refuses anything else outright.
        StorageResult<ShopRepository.SaleOutcome> result =
                repository.applySale(sale(UUID.randomUUID(), 1, 40, 0, 61)).get();
        assertTrue(result.failed(), "the CHECK constraint rejects a penalty above the floor");
        assertEquals(0L, wallet(repository), "nothing was credited");
        assertEquals(0, ledgerCount(repository));
    }

    private long wallet(SqliteShopRepository repository) throws Exception {
        try (Connection connection = SqliteDataSourceFactory.create(temp.resolve("economy.db")).getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT balance FROM currency_wallets WHERE player_uuid = ?")) {
            statement.setString(1, SELLER.toString());
            try (ResultSet row = statement.executeQuery()) {
                return row.next() ? row.getLong(1) : 0L;
            }
        }
    }

    private int ledgerCount(SqliteShopRepository repository) throws Exception {
        try (Connection connection = SqliteDataSourceFactory.create(temp.resolve("economy.db")).getConnection();
                Statement statement = connection.createStatement();
                ResultSet row = statement.executeQuery("SELECT COUNT(*) FROM currency_transactions")) {
            return row.next() ? row.getInt(1) : 0;
        }
    }

    private String ledgerReason(SqliteShopRepository repository) throws Exception {
        try (Connection connection = SqliteDataSourceFactory.create(temp.resolve("economy.db")).getConnection();
                Statement statement = connection.createStatement();
                ResultSet row = statement.executeQuery("SELECT reason FROM currency_transactions LIMIT 1")) {
            return row.next() ? row.getString(1) : "";
        }
    }
}
