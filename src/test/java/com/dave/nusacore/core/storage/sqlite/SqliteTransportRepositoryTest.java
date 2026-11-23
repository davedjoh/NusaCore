package com.dave.nusacore.core.storage.sqlite;

import com.dave.nusacore.core.currency.CurrencyMutation;
import com.dave.nusacore.core.currency.CurrencyReason;
import com.dave.nusacore.core.storage.StorageResult;
import com.dave.nusacore.core.transport.TransportPolicy;
import com.dave.nusacore.core.transport.TransportRegistration;
import com.dave.nusacore.core.transport.TransportRepository;
import com.dave.nusacore.core.transport.TransportRequest;
import com.dave.nusacore.core.transport.TransportResult;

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
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The transport repository against a real SQLite file, in the same database as the Scrip wallet.
 *
 * <p>These tests are the evidence for the claims the design rests on: a licence charges the wallet once and writes one
 * ledger row, a retried purchase charges nothing, an animal cannot be bought twice, the cap is enforced inside the
 * transaction, a release refunds nothing, and a death drops the row without touching the wallet.
 */
class SqliteTransportRepositoryTest {
    private static final UUID OWNER = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID OTHER = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID HORSE = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID DONKEY = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final Instant NOW = Instant.parse("2026-06-01T10:00:00Z");

    private static final TransportPolicy POLICY = new TransportPolicy(500, 0);

    @TempDir
    Path temp;

    private final List<AutoCloseable> opened = new ArrayList<>();

    @Test
    void buyingALicenceChargesTheWalletAndWritesOneLedgerRow() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, OWNER, 1_000);
        SqliteTransportRepository repository = open(database);

        TransportResult result = register(repository, OWNER, HORSE, POLICY);

        assertEquals(TransportResult.Status.REGISTERED, result.status());
        assertEquals(500, result.amount());
        assertEquals(500, balance(database, OWNER));
        assertEquals(1, ledgerCount(database, "TRANSPORT_LICENSE"));
        assertEquals(1, count(database, "SELECT COUNT(*) FROM transport_registrations"));
        assertTrue(result.registration().ownedBy(OWNER));
        assertEquals("minecraft:horse", result.registration().entityType());
    }

    @Test
    void anAnimalCannotBeBoughtTwice() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, OWNER, 1_000);
        grant(database, OTHER, 1_000);
        SqliteTransportRepository repository = open(database);
        register(repository, OWNER, HORSE, POLICY);

        TransportResult second = register(repository, OTHER, HORSE, POLICY);

        assertEquals(TransportResult.Status.ALREADY_REGISTERED, second.status());
        assertEquals(1_000, balance(database, OTHER), "a refused purchase must not charge");
        assertEquals(1, count(database, "SELECT COUNT(*) FROM transport_registrations"));
    }

    @Test
    void aRetriedPurchaseChargesNothing() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, OWNER, 1_000);
        SqliteTransportRepository repository = open(database);
        UUID operation = UUID.randomUUID();

        apply(repository, new TransportRequest.Register(OWNER, HORSE, "minecraft:horse", operation), POLICY);
        TransportResult again = apply(repository,
                new TransportRequest.Register(OWNER, HORSE, "minecraft:horse", operation), POLICY);

        assertEquals(TransportResult.Status.ALREADY_APPLIED, again.status());
        assertEquals(500, balance(database, OWNER), "the ledger operation id is the idempotency key");
        assertEquals(1, ledgerCount(database, "TRANSPORT_LICENSE"));
    }

    @Test
    void insufficientFundsLeaveNoRegistrationAndNoLedgerRow() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, OWNER, 100);
        SqliteTransportRepository repository = open(database);

        TransportResult result = register(repository, OWNER, HORSE, POLICY);

        assertEquals(TransportResult.Status.INSUFFICIENT_FUNDS, result.status());
        assertEquals(500, result.amount());
        assertEquals(100, balance(database, OWNER));
        assertEquals(0, ledgerCount(database, "TRANSPORT_LICENSE"));
        assertEquals(0, count(database, "SELECT COUNT(*) FROM transport_registrations"));
    }

    @Test
    void theCapIsEnforcedInsideTheTransaction() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, OWNER, 10_000);
        SqliteTransportRepository repository = open(database);
        TransportPolicy capped = new TransportPolicy(500, 2);

        register(repository, OWNER, HORSE, capped);
        register(repository, OWNER, DONKEY, capped);
        TransportResult third = register(repository, OWNER, UUID.randomUUID(), capped);

        assertEquals(TransportResult.Status.LIMIT_REACHED, third.status());
        assertEquals(2, third.amount(), "the answer names the cap");
        assertEquals(9_000, balance(database, OWNER), "only the two allowed licences were charged");
        assertEquals(2, count(database, "SELECT COUNT(*) FROM transport_registrations"));
    }

    @Test
    void releasingRefundsNothingAndFreesTheSlot() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, OWNER, 1_000);
        SqliteTransportRepository repository = open(database);
        TransportPolicy capped = new TransportPolicy(500, 1);
        register(repository, OWNER, HORSE, capped);

        TransportResult released = apply(repository, new TransportRequest.Release(OWNER, HORSE), capped);

        assertEquals(TransportResult.Status.RELEASED, released.status());
        assertEquals(0, released.amount(), "the price is a sink, so a release refunds nothing");
        assertEquals(500, balance(database, OWNER));
        assertEquals(0, count(database, "SELECT COUNT(*) FROM transport_registrations"));
        assertTrue(register(repository, OWNER, DONKEY, capped).changed(),
                "the freed slot can be used again");
    }

    @Test
    void onlyTheOwnerMayRelease() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, OWNER, 1_000);
        SqliteTransportRepository repository = open(database);
        register(repository, OWNER, HORSE, POLICY);

        TransportResult refused = apply(repository, new TransportRequest.Release(OTHER, HORSE), POLICY);

        assertEquals(TransportResult.Status.NOT_OWNER, refused.status());
        assertEquals(1, count(database, "SELECT COUNT(*) FROM transport_registrations"));
    }

    @Test
    void releasingSomethingUnregisteredIsRefused() throws Exception {
        Path database = temp.resolve("economy.db");
        SqliteTransportRepository repository = open(database);

        TransportResult refused = apply(repository, new TransportRequest.Release(OWNER, HORSE), POLICY);

        assertEquals(TransportResult.Status.UNKNOWN_TRANSPORT, refused.status());
    }

    @Test
    void aDeathDropsTheLicenceWithoutTouchingTheWallet() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, OWNER, 1_000);
        SqliteTransportRepository repository = open(database);
        register(repository, OWNER, HORSE, POLICY);

        apply(repository, new TransportRequest.ReleaseOnDeath(HORSE), POLICY);

        assertEquals(0, count(database, "SELECT COUNT(*) FROM transport_registrations"));
        assertEquals(500, balance(database, OWNER), "no refund, and no second charge either");
        assertEquals(1, ledgerCount(database, "TRANSPORT_LICENSE"), "the original purchase still stands in the ledger");
    }

    @Test
    void aDeathOfAnUnregisteredAnimalIsNotAnError() throws Exception {
        Path database = temp.resolve("economy.db");
        SqliteTransportRepository repository = open(database);

        StorageResult<TransportRepository.TransportApplyResult> result = repository.apply(
                new TransportRequest.ReleaseOnDeath(HORSE), POLICY).join();

        assertTrue(result.ok(), result.detail());
        assertEquals(0, count(database, "SELECT COUNT(*) FROM transport_registrations"));
    }

    @Test
    void anUnpricedPolicyRefusesThePurchase() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, OWNER, 1_000);
        SqliteTransportRepository repository = open(database);

        TransportResult result = register(repository, OWNER, HORSE, TransportPolicy.none());

        assertEquals(TransportResult.Status.NOT_CONFIGURED, result.status());
        assertEquals(1_000, balance(database, OWNER));
    }

    @Test
    void stateSurvivesAReopen() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, OWNER, 1_000);
        SqliteTransportRepository first = open(database);
        register(first, OWNER, HORSE, POLICY);
        first.close();
        opened.remove(first);

        SqliteTransportRepository second = open(database);
        TransportRepository.TransportSnapshot snapshot = second.loadAll().join().valueOrNull();
        assertNotNull(snapshot);
        assertTrue(snapshot.complete());
        assertEquals(1, snapshot.state().all().size());
        TransportRegistration registration = snapshot.state().of(HORSE).orElseThrow();
        assertEquals(OWNER, registration.ownerId());
        assertEquals("minecraft:horse", registration.entityType());
    }

    @Test
    void theTransportSchemaSharesTheEconomyFileWithoutTouchingOtherVersions() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, OWNER, 1_000);
        SqliteTransportRepository repository = open(database);
        register(repository, OWNER, HORSE, POLICY);

        try (Connection connection = source(database).getConnection()) {
            assertEquals(1, CurrencySchema.readVersion(connection), "the wallet schema version is untouched");
            assertEquals(TransportSchema.CURRENT_VERSION, TransportSchema.readVersion(connection));
        }
    }

    @Test
    void onePaymentCannotBuyTwoAnimals() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, OWNER, 1_000);
        SqliteTransportRepository repository = open(database);
        UUID operation = UUID.randomUUID();

        apply(repository, new TransportRequest.Register(OWNER, HORSE, "minecraft:horse", operation), POLICY);
        TransportResult second = apply(repository,
                new TransportRequest.Register(OWNER, DONKEY, "minecraft:donkey", operation), POLICY);

        assertEquals(TransportResult.Status.ALREADY_APPLIED, second.status());
        assertEquals(1, count(database, "SELECT COUNT(*) FROM transport_registrations"),
                "one ledger operation buys one licence");
        assertEquals(500, balance(database, OWNER));
    }

    // ---------------------------------------------------------------------------------------------------------

    private SqliteTransportRepository open(Path database) throws SQLException {
        SqliteTransportRepository repository =
                SqliteTransportRepository.open(database, Clock.fixed(NOW, ZoneOffset.UTC),
                        Executors.newSingleThreadExecutor());
        opened.add(repository);
        StorageResult<TransportRepository.TransportSnapshot> loaded = repository.loadAll().join();
        assertTrue(loaded.ok(), loaded.detail());
        return repository;
    }

    private static TransportResult register(SqliteTransportRepository repository, UUID actor, UUID entityId,
            TransportPolicy policy) {
        String type = entityId.equals(DONKEY) ? "minecraft:donkey" : "minecraft:horse";
        return apply(repository, new TransportRequest.Register(actor, entityId, type, UUID.randomUUID()), policy);
    }

    private static TransportResult apply(SqliteTransportRepository repository, TransportRequest request,
            TransportPolicy policy) {
        StorageResult<TransportRepository.TransportApplyResult> result = repository.apply(request, policy).join();
        assertTrue(result.ok(), result.detail());
        return result.valueOrNull().result();
    }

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
