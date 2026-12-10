package com.dave.nusacore.core.storage.sqlite;

import com.dave.nusacore.core.currency.CurrencyMutation;
import com.dave.nusacore.core.currency.CurrencyReason;
import com.dave.nusacore.core.storage.StorageResult;
import com.dave.nusacore.core.tax.TaxInvoice;
import com.dave.nusacore.core.tax.TaxKind;
import com.dave.nusacore.core.tax.TaxPolicy;
import com.dave.nusacore.core.tax.TaxRepository;
import com.dave.nusacore.core.tax.TaxRequest;
import com.dave.nusacore.core.tax.TaxResult;
import com.dave.nusacore.core.tax.TaxRules;
import com.dave.nusacore.core.tax.TaxState;
import com.dave.nusacore.core.tax.TaxableObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The tax repository against a real SQLite file, in the same database as the Scrip wallet.
 *
 * <p>These tests are the evidence for the claims the design rests on: an invoice is issued once per cycle, a payment
 * debits the wallet and writes exactly one ledger row, a retried payment charges nothing, insufficient funds leave the
 * invoice unpaid rather than creating a negative balance, and suspension follows the clock rather than a stored flag.
 */
class SqliteTaxRepositoryTest {
    private static final UUID PAYER = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID OTHER = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final Instant CREATED = Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant NOW = CREATED.plus(Duration.ofDays(31));

    /** Core 1000, belt 200, frontier 5000, frontier at 2 km, clan 300. */
    private static final TaxPolicy POLICY = new TaxPolicy(1_000, 200, 5_000, 2, 300);

    @TempDir
    Path temp;

    private final List<AutoCloseable> opened = new ArrayList<>();

    @Test
    void oneCycleIssuesOneInvoiceAndASecondRunIssuesNothing() throws Exception {
        Path database = temp.resolve("economy.db");
        SqliteTaxRepository repository = open(database, Clock.fixed(NOW, ZoneOffset.UTC));

        StorageResult<TaxRepository.TaxApplyResult> first = apply(repository,
                new TaxRequest.IssueDue(NOW), List.of(claim(0, 0, PAYER)), POLICY);
        assertEquals(TaxResult.Status.ISSUED, first.valueOrNull().result().status());
        assertEquals(1, first.valueOrNull().issued());
        assertEquals(1, count(database, "SELECT COUNT(*) FROM tax_invoices"));

        StorageResult<TaxRepository.TaxApplyResult> second = apply(repository,
                new TaxRequest.IssueDue(NOW), List.of(claim(0, 0, PAYER)), POLICY);
        assertEquals(TaxResult.Status.ALREADY_ISSUED, second.valueOrNull().result().status());
        assertEquals(0, second.valueOrNull().issued());
        assertEquals(1, count(database, "SELECT COUNT(*) FROM tax_invoices"),
                "the (kind, object, cycle) key is what makes issuing idempotent");
    }

    @Test
    void anObjectYoungerThanOneCycleIsNotBilledYet() throws Exception {
        Path database = temp.resolve("economy.db");
        Instant early = CREATED.plus(Duration.ofDays(10));
        SqliteTaxRepository repository = open(database, Clock.fixed(early, ZoneOffset.UTC));

        StorageResult<TaxRepository.TaxApplyResult> result = apply(repository,
                new TaxRequest.IssueDue(early), List.of(claim(0, 0, PAYER)), POLICY);

        assertEquals(TaxResult.Status.ALREADY_ISSUED, result.valueOrNull().result().status());
        assertEquals(0, count(database, "SELECT COUNT(*) FROM tax_invoices"),
                "GQ-058: the first invoice is due one full cycle after creation");
    }

    @Test
    void theInvoiceIsPricedByTheRingAtTheClaimsDistance() throws Exception {
        Path database = temp.resolve("economy.db");
        SqliteTaxRepository repository = open(database, Clock.fixed(NOW, ZoneOffset.UTC));

        apply(repository, new TaxRequest.IssueDue(NOW), List.of(
                claim(0, 0, PAYER),
                claim(80, 0, OTHER),
                claim(400, 0, OTHER)), POLICY);

        assertEquals(1_000, principalOf(database, "minecraft:overworld@0,0"));
        assertEquals(200, principalOf(database, "minecraft:overworld@80,0"),
                "chunk 80 is about 1288 blocks out, inside the belt");
        assertEquals(5_000, principalOf(database, "minecraft:overworld@400,0"),
                "chunk 400 is about 6408 blocks out, past the frontier cap");
    }

    @Test
    void aClaimOutsideTheOverworldIsBilledAtTheBeltFloor() throws Exception {
        Path database = temp.resolve("economy.db");
        SqliteTaxRepository repository = open(database, Clock.fixed(NOW, ZoneOffset.UTC));

        apply(repository, new TaxRequest.IssueDue(NOW), List.of(
                new TaxableObject(TaxKind.ASSET, TaxRules.objectKey("minecraft:the_nether", 400, 0),
                        PAYER, CREATED, 6_408L, TaxableObject.Pricing.BELT),
                new TaxableObject(TaxKind.ASSET, TaxRules.objectKey("minecraft:the_end", 0, 0),
                        OTHER, CREATED, 0L, TaxableObject.Pricing.BELT)), POLICY);

        assertEquals(200, principalOf(database, "minecraft:the_nether@400,0"),
                "the ring is meaningless in the Nether, so the belt floor applies instead of the frontier cap");
        assertEquals(200, principalOf(database, "minecraft:the_end@0,0"),
                "the End is billed too, not left as a tax-free dimension");
    }

    @Test
    void anUnconfiguredPolicyIssuesNothing() throws Exception {
        Path database = temp.resolve("economy.db");
        SqliteTaxRepository repository = open(database, Clock.fixed(NOW, ZoneOffset.UTC));

        StorageResult<TaxRepository.TaxApplyResult> result = apply(repository,
                new TaxRequest.IssueDue(NOW), List.of(claim(0, 0, PAYER)), TaxPolicy.none());

        assertEquals(TaxResult.Status.NOT_CONFIGURED, result.valueOrNull().result().status());
        assertEquals(0, count(database, "SELECT COUNT(*) FROM tax_invoices"));
    }

    @Test
    void payingDebitsTheWalletWritesOneLedgerRowAndSettlesTheInvoice() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, PAYER, 5_000);
        SqliteTaxRepository repository = open(database, Clock.fixed(NOW, ZoneOffset.UTC));
        UUID invoiceId = issueOne(repository, PAYER);

        StorageResult<TaxRepository.TaxApplyResult> paid = apply(repository,
                new TaxRequest.Pay(PAYER, invoiceId, 1_000, UUID.randomUUID()), List.of(), POLICY);

        assertEquals(TaxResult.Status.SETTLED, paid.valueOrNull().result().status());
        assertEquals(4_000, balance(database, PAYER));
        assertEquals(1, ledgerCount(database, "TAX_CLAIM"));
        assertTrue(paid.valueOrNull().state().invoice(invoiceId).orElseThrow().settled());
    }

    @Test
    void aPartialPaymentLeavesTheRestOwed() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, PAYER, 5_000);
        SqliteTaxRepository repository = open(database, Clock.fixed(NOW, ZoneOffset.UTC));
        UUID invoiceId = issueOne(repository, PAYER);

        StorageResult<TaxRepository.TaxApplyResult> paid = apply(repository,
                new TaxRequest.Pay(PAYER, invoiceId, 400, UUID.randomUUID()), List.of(), POLICY);

        assertEquals(TaxResult.Status.PAID, paid.valueOrNull().result().status());
        assertEquals(600, paid.valueOrNull().state().invoice(invoiceId).orElseThrow().outstanding());
        assertEquals(4_600, balance(database, PAYER));
    }

    @Test
    void aRetriedPaymentChargesNothingTheSecondTime() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, PAYER, 5_000);
        SqliteTaxRepository repository = open(database, Clock.fixed(NOW, ZoneOffset.UTC));
        UUID invoiceId = issueOne(repository, PAYER);
        UUID operation = UUID.randomUUID();

        apply(repository, new TaxRequest.Pay(PAYER, invoiceId, 1_000, operation), List.of(), POLICY);
        StorageResult<TaxRepository.TaxApplyResult> again = apply(repository,
                new TaxRequest.Pay(PAYER, invoiceId, 1_000, operation), List.of(), POLICY);

        assertEquals(TaxResult.Status.ALREADY_PAID, again.valueOrNull().result().status());
        assertEquals(4_000, balance(database, PAYER), "the ledger operation id is the idempotency key");
        assertEquals(1, ledgerCount(database, "TAX_CLAIM"));
    }

    @Test
    void insufficientFundsLeaveTheInvoiceUnpaidAndTheWalletUntouched() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, PAYER, 100);
        SqliteTaxRepository repository = open(database, Clock.fixed(NOW, ZoneOffset.UTC));
        UUID invoiceId = issueOne(repository, PAYER);

        StorageResult<TaxRepository.TaxApplyResult> refused = apply(repository,
                new TaxRequest.Pay(PAYER, invoiceId, 1_000, UUID.randomUUID()), List.of(), POLICY);

        assertEquals(TaxResult.Status.INSUFFICIENT_FUNDS, refused.valueOrNull().result().status());
        assertEquals(100, balance(database, PAYER));
        assertEquals(0, ledgerCount(database, "TAX_CLAIM"));
        assertEquals(1_000, refused.valueOrNull().state().invoice(invoiceId).orElseThrow().outstanding());
    }

    @Test
    void onePlayerCannotPayAnothersInvoice() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, OTHER, 5_000);
        SqliteTaxRepository repository = open(database, Clock.fixed(NOW, ZoneOffset.UTC));
        UUID invoiceId = issueOne(repository, PAYER);

        StorageResult<TaxRepository.TaxApplyResult> refused = apply(repository,
                new TaxRequest.Pay(OTHER, invoiceId, 1_000, UUID.randomUUID()), List.of(), POLICY);

        assertEquals(TaxResult.Status.NOT_PAYER, refused.valueOrNull().result().status());
        assertEquals(5_000, balance(database, OTHER));
    }

    @Test
    void anUnknownInvoiceIsRefused() throws Exception {
        Path database = temp.resolve("economy.db");
        SqliteTaxRepository repository = open(database, Clock.fixed(NOW, ZoneOffset.UTC));

        StorageResult<TaxRepository.TaxApplyResult> refused = apply(repository,
                new TaxRequest.Pay(PAYER, UUID.randomUUID(), 10, UUID.randomUUID()), List.of(), POLICY);

        assertEquals(TaxResult.Status.UNKNOWN_INVOICE, refused.valueOrNull().result().status());
    }

    @Test
    void autodebitPaysOnlyWhatThePayerEnabledAndOnlyWhenFunded() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, PAYER, 1_000);
        SqliteTaxRepository repository = open(database, Clock.fixed(NOW, ZoneOffset.UTC));
        UUID invoiceId = issueOne(repository, PAYER);

        // Off by default: nothing happens.
        StorageResult<TaxRepository.TaxApplyResult> idle = apply(repository,
                new TaxRequest.RunAutodebit(NOW), List.of(), POLICY);
        assertEquals(0, idle.valueOrNull().result().amount());
        assertEquals(1_000, balance(database, PAYER));

        apply(repository, new TaxRequest.SetAutodebit(PAYER, TaxKind.ASSET, true), List.of(), POLICY);
        StorageResult<TaxRepository.TaxApplyResult> ran = apply(repository,
                new TaxRequest.RunAutodebit(NOW), List.of(), POLICY);

        assertEquals(1, ran.valueOrNull().result().amount());
        assertEquals(0, balance(database, PAYER));
        assertTrue(ran.valueOrNull().state().invoice(invoiceId).orElseThrow().settled());
    }

    @Test
    void autodebitWithNoMoneyLeavesTheInvoiceUnpaidWithoutANegativeBalance() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, PAYER, 10);
        SqliteTaxRepository repository = open(database, Clock.fixed(NOW, ZoneOffset.UTC));
        UUID invoiceId = issueOne(repository, PAYER);
        apply(repository, new TaxRequest.SetAutodebit(PAYER, TaxKind.ASSET, true), List.of(), POLICY);

        StorageResult<TaxRepository.TaxApplyResult> ran = apply(repository,
                new TaxRequest.RunAutodebit(NOW), List.of(), POLICY);

        assertEquals(0, ran.valueOrNull().result().amount());
        assertEquals(10, balance(database, PAYER));
        assertEquals(1_000, ran.valueOrNull().state().invoice(invoiceId).orElseThrow().outstanding());
    }

    @Test
    void aSuspendedClaimIsDerivedFromTheClockAndRecoversWhenSettled() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, PAYER, 5_000);
        SqliteTaxRepository repository = open(database, Clock.fixed(NOW, ZoneOffset.UTC));
        UUID invoiceId = issueOne(repository, PAYER);

        TaxRepository.TaxSnapshot snapshot = repository.loadAll().join().valueOrNull();
        assertNotNull(snapshot);
        TaxState state = snapshot.state();

        Instant due = state.invoice(invoiceId).orElseThrow().dueAt();
        assertTrue(state.suspendedClaimKeys(due.plus(Duration.ofDays(1))).isEmpty(), "still inside grace");
        assertEquals(1, state.suspendedClaimKeys(due.plus(TaxRules.GRACE)).size(), "grace expired");

        apply(repository, new TaxRequest.Pay(PAYER, invoiceId, 1_000, UUID.randomUUID()), List.of(), POLICY);
        TaxState after = repository.loadAll().join().valueOrNull().state();
        assertTrue(after.suspendedClaimKeys(due.plus(Duration.ofDays(30))).isEmpty(),
                "GQ-048: settlement restores the claim");
    }

    @Test
    void stateSurvivesAReopen() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, PAYER, 5_000);
        SqliteTaxRepository first = open(database, Clock.fixed(NOW, ZoneOffset.UTC));
        UUID invoiceId = issueOne(first, PAYER);
        apply(first, new TaxRequest.SetAutodebit(PAYER, TaxKind.ASSET, true), List.of(), POLICY);
        first.close();
        opened.remove(first);

        SqliteTaxRepository second = open(database, Clock.fixed(NOW, ZoneOffset.UTC));
        TaxRepository.TaxSnapshot snapshot = second.loadAll().join().valueOrNull();
        assertNotNull(snapshot);
        assertTrue(snapshot.complete());
        assertEquals(1, snapshot.state().invoices().size());
        assertTrue(snapshot.state().invoice(invoiceId).isPresent());
        assertTrue(snapshot.state().autodebit(PAYER, TaxKind.ASSET));
    }

    @Test
    void theTaxSchemaSharesTheEconomyFileWithoutTouchingOtherVersions() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, PAYER, 10);
        SqliteTaxRepository repository = open(database, Clock.fixed(NOW, ZoneOffset.UTC));
        issueOne(repository, PAYER);

        try (Connection connection = source(database).getConnection()) {
            assertEquals(CurrencySchema.CURRENT_VERSION, CurrencySchema.readVersion(connection),
                "the wallet schema version is untouched");
            assertEquals(TaxSchema.CURRENT_VERSION, TaxSchema.readVersion(connection));
        }
    }

    @Test
    void aClanInvoiceUsesTheFlatClanPriceAndTheClanLedgerReason() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, PAYER, 1_000);
        SqliteTaxRepository repository = open(database, Clock.fixed(NOW, ZoneOffset.UTC));
        UUID guildId = UUID.randomUUID();

        apply(repository, new TaxRequest.IssueDue(NOW), List.of(new TaxableObject(
                TaxKind.CLAN, guildId.toString(), PAYER, CREATED, 0L)), POLICY);

        assertEquals(300, principalOf(database, guildId.toString()));
        UUID invoiceId = repository.loadAll().join().valueOrNull().state().invoices().get(0).id();
        apply(repository, new TaxRequest.Pay(PAYER, invoiceId, 300, UUID.randomUUID()), List.of(), POLICY);
        assertEquals(1, ledgerCount(database, "TAX_GUILD"));
        assertEquals(700, balance(database, PAYER));
    }

    // ---------------------------------------------------------------------------------------------------------

    private SqliteTaxRepository open(Path database, Clock clock) throws SQLException {
        SqliteTaxRepository repository = SqliteTaxRepository.open(database, clock, Executors.newSingleThreadExecutor());
        opened.add(repository);
        StorageResult<TaxRepository.TaxSnapshot> loaded = repository.loadAll().join();
        assertTrue(loaded.ok(), loaded.detail());
        return repository;
    }

    private static StorageResult<TaxRepository.TaxApplyResult> apply(SqliteTaxRepository repository,
            TaxRequest request, List<TaxableObject> candidates, TaxPolicy policy) {
        StorageResult<TaxRepository.TaxApplyResult> result = repository.apply(request, candidates, policy).join();
        assertTrue(result.ok(), result.detail());
        return result;
    }

    private static UUID issueOne(SqliteTaxRepository repository, UUID payer) {
        apply(repository, new TaxRequest.IssueDue(NOW), List.of(claim(0, 0, payer)), POLICY);
        return repository.loadAll().join().valueOrNull().state().invoices().get(0).id();
    }

    private static TaxableObject claim(int chunkX, int chunkZ, UUID payer) {
        return new TaxableObject(TaxKind.ASSET, TaxRules.objectKey("minecraft:overworld", chunkX, chunkZ),
                payer, CREATED, TaxCandidateDistance.of(chunkX, chunkZ));
    }

    /** Gives a player Scrip the same way the server does, through the real wallet repository. */
    private void grant(Path database, UUID player, long amount) throws SQLException {
        SqliteCurrencyRepository currency = SqliteCurrencyRepository.open(database,
                Executors.newSingleThreadExecutor());
        try {
            assertTrue(currency.loadAll().join().ok());
            StorageResult<?> applied = currency.apply(new CurrencyMutation(
                    UUID.randomUUID(), player, amount, CurrencyReason.ADMIN_GRANT, null, NOW)).join();
            assertTrue(applied.ok(), applied.detail());
        } finally {
            currency.close();
        }
    }

    private static SQLiteDataSource source(Path database) {
        return SqliteDataSourceFactory.create(database);
    }

    private static long balance(Path database, UUID player) throws SQLException {
        try (Connection connection = source(database).getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT balance FROM currency_wallets WHERE player_uuid = ?")) {
            statement.setString(1, player.toString());
            try (ResultSet row = statement.executeQuery()) {
                return row.next() ? row.getLong(1) : 0L;
            }
        }
    }

    private static long principalOf(Path database, String objectKey) throws SQLException {
        try (Connection connection = source(database).getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT principal FROM tax_invoices WHERE object_key = ?")) {
            statement.setString(1, objectKey);
            try (ResultSet row = statement.executeQuery()) {
                return row.next() ? row.getLong(1) : -1L;
            }
        }
    }

    private static int ledgerCount(Path database, String reason) throws SQLException {
        try (Connection connection = source(database).getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT COUNT(*) FROM currency_transactions WHERE reason = ?")) {
            statement.setString(1, reason);
            try (ResultSet row = statement.executeQuery()) {
                return row.next() ? row.getInt(1) : -1;
            }
        }
    }

    private static int count(Path database, String sql) throws SQLException {
        try (Connection connection = source(database).getConnection();
                Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery(sql)) {
            return result.next() ? result.getInt(1) : -1;
        }
    }

    /** Distance helper mirroring the server's horizontal chunk-centre measurement, without needing a game. */
    private static final class TaxCandidateDistance {
        private TaxCandidateDistance() {
        }

        static long of(int chunkX, int chunkZ) {
            double centreX = chunkX * 16.0 + 8.0;
            double centreZ = chunkZ * 16.0 + 8.0;
            return Math.round(Math.sqrt(centreX * centreX + centreZ * centreZ));
        }
    }

    @org.junit.jupiter.api.BeforeAll
    static void bootstrap() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @org.junit.jupiter.api.AfterEach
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
}
