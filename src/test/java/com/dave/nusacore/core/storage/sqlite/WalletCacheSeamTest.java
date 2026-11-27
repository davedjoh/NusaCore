package com.dave.nusacore.core.storage.sqlite;

import com.dave.nusacore.core.currency.CurrencyMutation;
import com.dave.nusacore.core.currency.CurrencyReason;
import com.dave.nusacore.core.currency.CurrencyService;
import com.dave.nusacore.core.quest.QuestDefinition;
import com.dave.nusacore.core.quest.QuestObjective;
import com.dave.nusacore.core.quest.QuestObjectiveKind;
import com.dave.nusacore.core.quest.QuestRepository;
import com.dave.nusacore.core.quest.QuestRequest;
import com.dave.nusacore.core.quest.QuestResult;
import com.dave.nusacore.core.quest.QuestReward;
import com.dave.nusacore.core.shop.BulkPricing;
import com.dave.nusacore.core.shop.ShopCatalog;
import com.dave.nusacore.core.shop.ShopConfig;
import com.dave.nusacore.core.shop.ShopResult;
import com.dave.nusacore.core.shop.ShopService;
import com.dave.nusacore.core.storage.StorageResult;
import com.dave.nusacore.core.tax.TaxKind;
import com.dave.nusacore.core.tax.TaxPolicy;
import com.dave.nusacore.core.tax.TaxRepository;
import com.dave.nusacore.core.tax.TaxRequest;
import com.dave.nusacore.core.tax.TaxRules;
import com.dave.nusacore.core.tax.TaxableObject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The seam the audit called out: the shop, quest and tax modules write {@code currency_wallets} in their own
 * transactions, so the {@link CurrencyService} cache only follows them if their post-commit balance is published.
 *
 * <p>Each test opens the real economy database through both repositories, drives the real service for one sale, quest
 * reward or tax payment, and reads the wallet back through {@link CurrencyService#balance}. A re-read of the database
 * would pass a weaker assertion, so the balance is compared to the committed row, not to a recorded call.
 */
class WalletCacheSeamTest {
    private static final UUID PLAYER = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final Instant CREATED = Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant NOW = CREATED.plus(Duration.ofDays(31));
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final TaxPolicy POLICY = new TaxPolicy(1_000, 200, 5_000, 2, 300);
    private static final BulkPricing PRICING = new BulkPricing(16, 2, 40, 1);
    private static final ShopCatalog CATALOG = new ShopCatalog(Map.of("minecraft:wheat", 100L));

    @TempDir
    Path temp;

    private final List<AutoCloseable> opened = new ArrayList<>();

    @AfterEach
    void closeEverything() {
        for (AutoCloseable closeable : opened) {
            try {
                closeable.close();
            } catch (Exception ignored) {
                // A test failure is reported by its assertion, not by a close in teardown.
            }
        }
        opened.clear();
    }

    @Test
    void aRealSaleLeavesTheWalletCacheOnTheSoldBalance() throws Exception {
        Path database = temp.resolve("economy.db");
        CurrencyService currency = currency(database);

        SqliteShopRepository shop = SqliteShopRepository.open(database, "nusacore-seam-shop",
                currency::publishCommitted);
        opened.add(shop);
        ShopService service = new ShopService(shop, new ShopConfig.Configured(CATALOG, PRICING), CLOCK);
        service.load().join();
        opened.add(service::close);

        ShopResult sale = service.sell(PLAYER, "minecraft:wheat", 16).join();

        assertTrue(sale.ok(), sale.messageKey());
        assertEquals(1_600L, balance(database), "the sale committed 16 units at 100 Scrip with no penalty");
        assertEquals(1_600L, currency.balance(PLAYER).orElseThrow(),
                "the cache must follow the wallet the sale committed");
    }

    @Test
    void aRealQuestRewardLeavesTheWalletCacheOnTheRewardBalance() throws Exception {
        Path database = temp.resolve("economy.db");
        CurrencyService currency = currency(database);

        SqliteQuestRepository quests = SqliteQuestRepository.open(database, CLOCK, "nusacore-seam-quest",
                currency::publishCommitted);
        opened.add(quests);
        assertTrue(quests.loadAll().join().ok());
        UUID questId = UUID.randomUUID();
        QuestDefinition definition = QuestDefinition.personal(questId, "Seam quest",
                new QuestObjective(QuestObjectiveKind.BLOCK_BREAK, ""), 1,
                QuestReward.personal(0, 250, List.of()), NOW);
        assertTrue(apply(quests, new QuestRequest.Create(PLAYER, definition)).ok());
        QuestResult completed = apply(quests, new QuestRequest.Signal(PLAYER, QuestObjectiveKind.BLOCK_BREAK,
                "minecraft:stone", 1)).valueOrNull().result();

        assertEquals(QuestResult.Status.COMPLETED, completed.status());
        assertEquals(250L, balance(database));
        assertEquals(250L, currency.balance(PLAYER).orElseThrow(),
                "the cache must follow the reward the quest committed");
    }

    @Test
    void aRealTaxPaymentLeavesTheWalletCacheOnThePaidBalance() throws Exception {
        Path database = temp.resolve("economy.db");
        CurrencyService currency = currency(database);
        grant(database, 1_500);

        SqliteTaxRepository tax = SqliteTaxRepository.open(database, CLOCK, "nusacore-seam-tax",
                currency::publishCommitted);
        opened.add(tax);
        assertTrue(tax.loadAll().join().ok());
        assertTrue(tax.apply(new TaxRequest.IssueDue(NOW), List.of(new TaxableObject(TaxKind.ASSET,
                TaxRules.objectKey("minecraft:overworld", 0, 0), PLAYER, CREATED, 0L)), POLICY).join().ok());
        UUID invoice = tax.loadAll().join().valueOrNull().state().invoices().get(0).id();

        StorageResult<TaxRepository.TaxApplyResult> paid = tax.apply(
                new TaxRequest.Pay(PLAYER, invoice, 1_000, UUID.randomUUID()), List.of(), POLICY).join();

        assertTrue(paid.ok(), paid.detail());
        assertEquals(500L, balance(database), "the payment debited the wallet the tax transaction committed");
        assertEquals(500L, currency.balance(PLAYER).orElseThrow(),
                "the cache must follow the debit the tax transaction committed");
    }

    /** The real cache over the real wallet repository, loaded and ready before the module writes. */
    private CurrencyService currency(Path database) throws Exception {
        SqliteCurrencyRepository repository = SqliteCurrencyRepository.open(database, "nusacore-seam-currency");
        CurrencyService service = new CurrencyService(repository, Runnable::run);
        opened.add(service::close);
        assertTrue(service.load().join().ok());
        assertEquals(0L, service.balance(PLAYER).orElseThrow(), "a fresh wallet starts empty");
        return service;
    }

    /** Gives the payer Scrip the way the server does, through the real wallet repository. */
    private void grant(Path database, long amount) throws Exception {
        SqliteCurrencyRepository repository = SqliteCurrencyRepository.open(database, "nusacore-seam-grant");
        try {
            assertTrue(repository.loadAll().join().ok());
            StorageResult<?> applied = repository.apply(new CurrencyMutation(UUID.randomUUID(), PLAYER, amount,
                    CurrencyReason.ADMIN_GRANT, null, NOW)).join();
            assertTrue(applied.ok(), applied.detail());
        } finally {
            repository.close();
        }
    }

    private static StorageResult<QuestRepository.QuestApplyResult> apply(SqliteQuestRepository repository,
            QuestRequest request) {
        StorageResult<QuestRepository.QuestApplyResult> result = repository.apply(request).join();
        assertTrue(result.ok(), result.detail());
        return result;
    }

    private static long balance(Path database) throws Exception {
        try (Connection connection = SqliteDataSourceFactory.create(database).getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT balance FROM currency_wallets WHERE player_uuid = ?")) {
            statement.setString(1, PLAYER.toString());
            try (ResultSet row = statement.executeQuery()) {
                return row.next() ? row.getLong(1) : 0L;
            }
        }
    }
}
