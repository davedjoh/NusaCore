package com.dave.nusacore.server.storage;

import com.dave.nusacore.core.claim.ClaimKey;
import com.dave.nusacore.core.storage.sqlite.SqliteDataSourceFactory;
import com.dave.nusacore.core.storage.sqlite.SqliteTaxRepository;
import com.dave.nusacore.core.tax.TaxKind;
import com.dave.nusacore.core.tax.TaxPolicy;
import com.dave.nusacore.core.tax.TaxService;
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
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The periodic sweep, which is what makes the tax engine work on a server that never restarts.
 *
 * <p>Before this existed, invoices were issued only on {@code SERVER_STARTED} and autodebit was never attempted at all.
 * A server up for two months would have issued cycle 1 and stopped, and no enabled autodebit would ever have run.
 *
 * <p>These tests drive {@link TaxStorageLifecycle#sweep(TaxService)} against a real repository, so they exercise the
 * exact request sequence the tick thread submits.
 */
class TaxSweepTest {
    private static final UUID PAYER = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final Instant CREATED = Instant.parse("2026-01-01T00:00:00Z");
    private static final TaxPolicy POLICY = new TaxPolicy(1_000, 200, 5_000, 2, 300);

    @TempDir
    Path temp;

    private final List<AutoCloseable> opened = new ArrayList<>();
    private final AtomicReference<Set<ClaimKey>> published = new AtomicReference<>(Set.of());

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
    void aSecondCycleIsIssuedWithoutARestart() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, PAYER, 10_000);

        // First sweep at day 31: cycle 1 is issued.
        TaxService atDay31 = service(database, CREATED.plus(Duration.ofDays(31)));
        sweepAndWait(atDay31);
        assertEquals(1, atDay31.invoices().size());
        assertEquals(1, atDay31.invoices().get(0).cycle());
        atDay31.close();

        // The server keeps running. A later sweep must issue cycle 2, which only a periodic sweep can do.
        TaxService atDay61 = service(database, CREATED.plus(Duration.ofDays(61)));
        sweepAndWait(atDay61);
        assertEquals(2, atDay61.invoices().size(), "cycle 2 is issued without a restart");
        assertTrue(atDay61.invoices().stream().anyMatch(invoice -> invoice.cycle() == 2));
    }

    @Test
    void theSweepPaysAnEnabledAutodebit() throws Exception {
        Path database = temp.resolve("economy.db");
        grant(database, PAYER, 10_000);

        TaxService day31 = service(database, CREATED.plus(Duration.ofDays(31)));
        sweepAndWait(day31);
        day31.apply(new com.dave.nusacore.core.tax.TaxRequest.SetAutodebit(PAYER, TaxKind.ASSET, true)).join();
        day31.close();

        TaxService later = service(database, CREATED.plus(Duration.ofDays(32)));
        sweepAndWait(later);

        assertEquals(9_000, wallet(database, PAYER), "autodebit settled the 1000 invoice");
        assertTrue(later.invoices().stream().allMatch(invoice -> invoice.settled()));
    }

    @Test
    void theSweepSuspendsAClaimWhoseGraceExpiredWithNoRequest() throws Exception {
        Path database = temp.resolve("economy.db");

        TaxService day31 = service(database, CREATED.plus(Duration.ofDays(31)));
        sweepAndWait(day31);
        assertTrue(published.get().isEmpty(), "still inside grace on day 31");
        day31.close();

        // Nothing is issued and nothing is paid here. Only time passed, which is exactly the case that used to go
        // unnoticed: the invoice already existed, and grace simply ran out.
        TaxService day40 = service(database, CREATED.plus(Duration.ofDays(40)));
        sweepAndWait(day40);

        assertEquals(Set.of(ClaimKey.fromChunk("minecraft:overworld", 0, 0)), published.get(),
                "a sweep republishes suspension even when it issued and paid nothing");
    }

    @Test
    void aSweepOnAnUnreadyServiceDoesNothing() {
        TaxService unready = new TaxService(
                new ThrowingRepository(),
                () -> POLICY,
                List::of,
                published::set,
                Clock.systemUTC());

        sweepAndWait(unready);

        assertTrue(published.get().isEmpty(), "no sweep work happens before the initial load");
    }

    // ---------------------------------------------------------------------------------------------------------

    private TaxService service(Path database, Instant now) throws Exception {
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        TaxService service = new TaxService(
                SqliteTaxRepository.open(database, clock, Executors.newSingleThreadExecutor()),
                () -> POLICY,
                () -> List.of(new TaxableObject(TaxKind.ASSET, "minecraft:overworld@0,0", PAYER, CREATED, 0L)),
                published::set,
                clock);
        opened.add(service::close);
        assertTrue(service.load().join().ok());
        return service;
    }

    /** Runs one sweep and waits for it, so the next assertion sees the committed result. */
    private static void sweepAndWait(TaxService service) {
        var finished = TaxStorageLifecycle.sweep(service);
        if (finished != null) {
            finished.join();
        }
    }

    private void grant(Path database, UUID player, long amount) throws Exception {
        var currency = com.dave.nusacore.core.storage.sqlite.SqliteCurrencyRepository.open(database,
                "nusacore-tax-sweep-test");
        try {
            assertTrue(currency.loadAll().join().ok());
            assertTrue(currency.apply(new com.dave.nusacore.core.currency.CurrencyMutation(
                    UUID.randomUUID(), player, amount,
                    com.dave.nusacore.core.currency.CurrencyReason.ADMIN_GRANT, null, CREATED)).join().ok());
        } finally {
            currency.close();
        }
    }

    private static long wallet(Path database, UUID player) throws Exception {
        try (Connection connection = SqliteDataSourceFactory.create(database).getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT balance FROM currency_wallets WHERE player_uuid = ?")) {
            statement.setString(1, player.toString());
            try (ResultSet row = statement.executeQuery()) {
                return row.next() ? row.getLong(1) : 0L;
            }
        }
    }

    /** A repository that refuses everything, for the unready case. */
    private static final class ThrowingRepository implements com.dave.nusacore.core.tax.TaxRepository {
        @Override
        public java.util.concurrent.CompletableFuture<com.dave.nusacore.core.storage.StorageResult<TaxSnapshot>>
                loadAll() {
            return java.util.concurrent.CompletableFuture.completedFuture(
                    com.dave.nusacore.core.storage.StorageResult.failure(
                            com.dave.nusacore.core.storage.StorageFailure.FAILURE, "test"));
        }

        @Override
        public java.util.concurrent.CompletableFuture<
                com.dave.nusacore.core.storage.StorageResult<TaxApplyResult>> apply(
                com.dave.nusacore.core.tax.TaxRequest request, List<TaxableObject> candidates, TaxPolicy policy) {
            throw new AssertionError("an unready service must not reach the repository");
        }

        @Override
        public void close() {
        }
    }

    @org.junit.jupiter.api.BeforeAll
    static void bootstrap() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }
}
