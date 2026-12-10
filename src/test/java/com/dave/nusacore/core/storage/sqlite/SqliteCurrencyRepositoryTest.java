package com.dave.nusacore.core.storage.sqlite;

import com.dave.nusacore.core.currency.CurrencyMutation;
import com.dave.nusacore.core.currency.CurrencyMutationResult;
import com.dave.nusacore.core.currency.CurrencyReason;
import com.dave.nusacore.core.currency.CurrencyRepository;
import com.dave.nusacore.core.currency.CurrencyTransfer;
import com.dave.nusacore.core.currency.CurrencyTransferResult;
import com.dave.nusacore.core.storage.StorageFailure;
import com.dave.nusacore.core.storage.StorageResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class SqliteCurrencyRepositoryTest {
    private static final UUID PLAYER = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private static final UUID OTHER = UUID.fromString("22222222-3333-4444-5555-666666666666");
    private static final UUID OPERATION = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");
    private static final String WORKER = "nusacore-currency-storage-test";
    private static final Instant TIME = Instant.parse("2026-01-02T03:04:05Z");

    @TempDir
    Path directory;

    @Test
    void grantDebitAndRestartPreserveBalanceAndLedger() throws Exception {
        Path file = directory.resolve("currency.db");
        CurrencyMutation grant = mutation(OPERATION, 1_000);
        try (var repository = SqliteCurrencyRepository.open(file, WORKER)) {
            assertTrue(await(repository.apply(grant)).valueOrNull().changed());
            assertEquals(750, await(repository.apply(mutation(UUID.randomUUID(), -250))).valueOrNull().balanceAfter());
            assertEquals(750, await(repository.loadAll()).valueOrNull().balances().get(PLAYER));
        }
        try (var reopened = SqliteCurrencyRepository.open(file, WORKER)) {
            var snapshot = await(reopened.loadAll()).valueOrNull();
            assertEquals(750, snapshot.balances().get(PLAYER));
            assertTrue(snapshot.complete());
        }
    }

    @Test
    void insufficientDebitDoesNotChangeBalance() throws Exception {
        try (var repository = SqliteCurrencyRepository.open(directory.resolve("currency.db"), WORKER)) {
            assertEquals(CurrencyMutationResult.Status.INSUFFICIENT_FUNDS,
                    await(repository.apply(mutation(UUID.randomUUID(), -1))).valueOrNull().status());
            assertTrue(await(repository.loadAll()).valueOrNull().balances().isEmpty());
        }
    }

    @Test
    void replayIsReturnedWithoutASecondLedgerRowAndConflictIsRejected() throws Exception {
        try (var repository = SqliteCurrencyRepository.open(directory.resolve("currency.db"), WORKER)) {
            var first = await(repository.apply(mutation(OPERATION, 25))).valueOrNull();
            var replay = await(repository.apply(mutation(OPERATION, 25))).valueOrNull();
            var conflict = await(repository.apply(new CurrencyMutation(OPERATION, PLAYER, 30,
                    CurrencyReason.ADMIN_GRANT, "changed", TIME))).valueOrNull();
            var changedPlayer = await(repository.apply(new CurrencyMutation(OPERATION,
                    UUID.fromString("22222222-3333-4444-5555-666666666666"), 25,
                    CurrencyReason.ADMIN_GRANT, "test", TIME.plusSeconds(2)))).valueOrNull();
            var changedReason = await(repository.apply(new CurrencyMutation(OPERATION, PLAYER, 25,
                    CurrencyReason.QUEST_REWARD, "test", TIME.plusSeconds(3)))).valueOrNull();
            var changedReference = await(repository.apply(new CurrencyMutation(OPERATION, PLAYER, 25,
                    CurrencyReason.ADMIN_GRANT, "different", TIME.plusSeconds(4)))).valueOrNull();
            var timestampReplay = await(repository.apply(new CurrencyMutation(OPERATION, PLAYER, 25,
                    CurrencyReason.ADMIN_GRANT, "test", TIME.plusSeconds(1)))).valueOrNull();
            assertEquals(CurrencyMutationResult.Status.APPLIED, first.status());
            assertEquals(CurrencyMutationResult.Status.REPLAYED, replay.status());
            assertEquals(CurrencyMutationResult.Status.IDEMPOTENCY_CONFLICT, conflict.status());
            assertEquals(CurrencyMutationResult.Status.IDEMPOTENCY_CONFLICT, changedPlayer.status());
            assertEquals(CurrencyMutationResult.Status.IDEMPOTENCY_CONFLICT, changedReason.status());
            assertEquals(CurrencyMutationResult.Status.IDEMPOTENCY_CONFLICT, changedReference.status());
            assertEquals(CurrencyMutationResult.Status.REPLAYED, timestampReplay.status());
            assertEquals(25, await(repository.loadAll()).valueOrNull().balances().get(PLAYER));
            try (var connection = SqliteDataSourceFactory.create(directory.resolve("currency.db")).getConnection();
                    var statement = connection.createStatement();
                    var rows = statement.executeQuery("SELECT COUNT(*) FROM currency_transactions")) {
                assertTrue(rows.next());
                assertEquals(1, rows.getInt(1));
            }
        }
    }

    @Test
    void semanticReplayAcrossReopenPreservesOriginalAuditTimestampAndReceipt() throws Exception {
        Path file = directory.resolve("replay.db");
        var firstMutation = mutation(OPERATION, 25);
        CurrencyMutationResult first;
        try (var repository = SqliteCurrencyRepository.open(file, WORKER)) {
            first = await(repository.apply(firstMutation)).valueOrNull();
        }
        try (var repository = SqliteCurrencyRepository.open(file, WORKER)) {
            var replay = await(repository.apply(new CurrencyMutation(OPERATION, PLAYER, 25,
                    CurrencyReason.ADMIN_GRANT, "test", TIME.plusSeconds(10)))).valueOrNull();
            assertEquals(CurrencyMutationResult.Status.REPLAYED, replay.status());
            assertEquals(first.balanceBefore(), replay.balanceBefore());
            assertEquals(first.balanceAfter(), replay.balanceAfter());
            try (var connection = SqliteDataSourceFactory.create(file).getConnection();
                    var statement = connection.createStatement();
                    var rows = statement.executeQuery("SELECT COUNT(*), occurred_at FROM currency_transactions")) {
                assertTrue(rows.next());
                assertEquals(1, rows.getInt(1));
                assertEquals(TIME.toString(), rows.getString(2));
            }
        }
    }

    @Test
    void overflowAndZeroDeltaAreRejectedBeforeWriting() throws Exception {
        try (var repository = SqliteCurrencyRepository.open(directory.resolve("currency.db"), WORKER)) {
            assertThrows(IllegalArgumentException.class, () -> mutation(UUID.randomUUID(), 0));
            var max = await(repository.apply(mutation(UUID.randomUUID(), Long.MAX_VALUE))).valueOrNull();
            assertEquals(CurrencyMutationResult.Status.APPLIED, max.status());
            var overflow = await(repository.apply(mutation(UUID.randomUUID(), 1))).valueOrNull();
            assertEquals(CurrencyMutationResult.Status.OVERFLOW, overflow.status());
            assertEquals(Long.MAX_VALUE, await(repository.loadAll()).valueOrNull().balances().get(PLAYER));
        }
    }

    @Test
    void transferMovesScripAndWritesBothLedgerRowsInOneCommit() throws Exception {
        Path file = directory.resolve("transfer.db");
        CurrencyTransfer transfer = new CurrencyTransfer(OPERATION, PLAYER, OTHER, 250, TIME);
        try (var repository = SqliteCurrencyRepository.open(file, WORKER)) {
            await(repository.apply(mutation(UUID.randomUUID(), 1_000)));
            var result = await(repository.transfer(transfer)).valueOrNull();

            assertEquals(CurrencyTransferResult.Status.APPLIED, result.status());
            assertEquals(750, result.fromBalanceAfter());
            assertEquals(250, result.toBalanceAfter());
            assertTrue(result.outLedgerId() > 0);
            assertTrue(result.inLedgerId() > result.outLedgerId());
            var balances = await(repository.loadAll()).valueOrNull().balances();
            assertEquals(750, balances.get(PLAYER));
            assertEquals(250, balances.get(OTHER));

            try (var connection = SqliteDataSourceFactory.create(file).getConnection();
                    var statement = connection.prepareStatement(
                            "SELECT operation_id, player_uuid, delta, reason, reference, occurred_at"
                                    + " FROM currency_transactions ORDER BY id")) {
                try (var rows = statement.executeQuery()) {
                    assertTrue(rows.next());
                    assertEquals(PLAYER.toString(), rows.getString(2), "the grant row comes first");
                    assertTrue(rows.next());
                    assertEquals(OPERATION.toString(), rows.getString(1));
                    assertEquals(PLAYER.toString(), rows.getString(2));
                    assertEquals(-250, rows.getLong(3));
                    assertEquals(CurrencyReason.TRANSFER_OUT.name(), rows.getString(4));
                    assertEquals("to:" + OTHER, rows.getString(5));
                    assertEquals(TIME.toString(), rows.getString(6));
                    assertTrue(rows.next());
                    assertEquals(transfer.inboundOperationId().toString(), rows.getString(1),
                            "the receiver row uses the derived id");
                    assertEquals(OTHER.toString(), rows.getString(2));
                    assertEquals(250, rows.getLong(3));
                    assertEquals(CurrencyReason.TRANSFER_IN.name(), rows.getString(4));
                    assertEquals("from:" + PLAYER, rows.getString(5));
                    assertEquals(TIME.toString(), rows.getString(6), "both rows carry the same instant");
                }
            }
        }
    }

    @Test
    void transferReplayReturnsTheOriginalPairWithoutWritingAgain() throws Exception {
        Path file = directory.resolve("transfer-replay.db");
        CurrencyTransfer transfer = new CurrencyTransfer(OPERATION, PLAYER, OTHER, 250, TIME);
        CurrencyTransferResult first;
        try (var repository = SqliteCurrencyRepository.open(file, WORKER)) {
            await(repository.apply(mutation(UUID.randomUUID(), 1_000)));
            first = await(repository.transfer(transfer)).valueOrNull();
        }
        try (var repository = SqliteCurrencyRepository.open(file, WORKER)) {
            var replay = await(repository.transfer(
                    new CurrencyTransfer(OPERATION, PLAYER, OTHER, 250, TIME.plusSeconds(30)))).valueOrNull();
            assertEquals(CurrencyTransferResult.Status.REPLAYED, replay.status());
            assertEquals(first.fromBalanceBefore(), replay.fromBalanceBefore());
            assertEquals(first.fromBalanceAfter(), replay.fromBalanceAfter());
            assertEquals(first.toBalanceBefore(), replay.toBalanceBefore());
            assertEquals(first.toBalanceAfter(), replay.toBalanceAfter());
            var balances = await(repository.loadAll()).valueOrNull().balances();
            assertEquals(750, balances.get(PLAYER));
            assertEquals(250, balances.get(OTHER));
            try (var connection = SqliteDataSourceFactory.create(file).getConnection();
                    var statement = connection.createStatement();
                    var rows = statement.executeQuery("SELECT COUNT(*) FROM currency_transactions")) {
                assertTrue(rows.next());
                assertEquals(3, rows.getInt(1), "one grant and one two-row transfer, nothing more");
            }
        }
    }

    @Test
    void transferWithoutFundsWritesNothing() throws Exception {
        Path file = directory.resolve("transfer-poor.db");
        try (var repository = SqliteCurrencyRepository.open(file, WORKER)) {
            var result = await(repository.transfer(
                    new CurrencyTransfer(OPERATION, PLAYER, OTHER, 1, TIME))).valueOrNull();
            assertEquals(CurrencyTransferResult.Status.INSUFFICIENT_FUNDS, result.status());
            assertEquals(0, result.fromBalanceAfter());
            assertEquals(0, result.toBalanceAfter());
            assertTrue(await(repository.loadAll()).valueOrNull().balances().isEmpty());
            try (var connection = SqliteDataSourceFactory.create(file).getConnection();
                    var statement = connection.createStatement();
                    var rows = statement.executeQuery("SELECT COUNT(*) FROM currency_transactions")) {
                assertTrue(rows.next());
                assertEquals(0, rows.getInt(1));
            }
        }
    }

    @Test
    void transferOpensAReceiverWalletThatNeverHeldScrip() throws Exception {
        try (var repository = SqliteCurrencyRepository.open(directory.resolve("transfer-new.db"), WORKER)) {
            await(repository.apply(mutation(UUID.randomUUID(), 100)));
            var result = await(repository.transfer(
                    new CurrencyTransfer(OPERATION, PLAYER, OTHER, 40, TIME))).valueOrNull();
            assertEquals(CurrencyTransferResult.Status.APPLIED, result.status());
            assertEquals(0, result.toBalanceBefore());
            assertEquals(40, result.toBalanceAfter());
            assertEquals(60, await(repository.loadAll()).valueOrNull().balances().get(PLAYER));
        }
    }

    @Test
    void aChangedTransferIntentIsAConflictAndMovesNothing() throws Exception {
        try (var repository = SqliteCurrencyRepository.open(directory.resolve("transfer-conflict.db"), WORKER)) {
            await(repository.apply(mutation(UUID.randomUUID(), 100)));
            await(repository.transfer(new CurrencyTransfer(OPERATION, PLAYER, OTHER, 40, TIME)));
            var conflict = await(repository.transfer(
                    new CurrencyTransfer(OPERATION, PLAYER, OTHER, 41, TIME))).valueOrNull();
            assertEquals(CurrencyTransferResult.Status.IDEMPOTENCY_CONFLICT, conflict.status());
            var third = UUID.fromString("33333333-4444-5555-6666-777777777777");
            var otherReceiver = await(repository.transfer(
                    new CurrencyTransfer(OPERATION, PLAYER, third, 40, TIME))).valueOrNull();
            assertEquals(CurrencyTransferResult.Status.IDEMPOTENCY_CONFLICT, otherReceiver.status());
            var balances = await(repository.loadAll()).valueOrNull().balances();
            assertEquals(60, balances.get(PLAYER));
            assertEquals(40, balances.get(OTHER));
            assertNull(balances.get(third));
        }
    }

    @Test
    void aRejectedReceiverRowRollsBackTheSenderDebit() throws Exception {
        Path file = directory.resolve("transfer-rollback.db");
        CurrencyTransfer transfer = new CurrencyTransfer(OPERATION, PLAYER, OTHER, 40, TIME);
        try (var repository = SqliteCurrencyRepository.open(file, WORKER)) {
            await(repository.apply(mutation(UUID.randomUUID(), 100)));
            // Occupy the id the receiver row needs, so the second insert fails after the sender's upsert ran.
            try (var connection = SqliteDataSourceFactory.create(file).getConnection();
                    var statement = connection.prepareStatement(
                            "INSERT INTO currency_transactions(operation_id, player_uuid, delta, balance_before,"
                                    + " balance_after, reason, reference, occurred_at)"
                                    + " VALUES(?, ?, ?, ?, ?, ?, ?, ?)")) {
                statement.setString(1, transfer.inboundOperationId().toString());
                statement.setString(2, OTHER.toString());
                statement.setLong(3, 1);
                statement.setLong(4, 0);
                statement.setLong(5, 1);
                statement.setString(6, CurrencyReason.OTHER.name());
                statement.setString(7, null);
                statement.setString(8, TIME.toString());
                statement.executeUpdate();
            }

            var result = await(repository.transfer(transfer));
            assertEquals(StorageFailure.FAILURE, result.failureOrNull());
            var balances = await(repository.loadAll()).valueOrNull().balances();
            assertEquals(100, balances.get(PLAYER), "the debit must roll back with the failed credit");
            assertNull(balances.get(OTHER));
        }
    }

    @Test
    void aTransferNeedsTwoDifferentPlayersAndAPositiveAmount() {
        assertThrows(IllegalArgumentException.class,
                () -> new CurrencyTransfer(OPERATION, PLAYER, PLAYER, 1, TIME));
        assertThrows(IllegalArgumentException.class,
                () -> new CurrencyTransfer(OPERATION, PLAYER, OTHER, 0, TIME));
        assertThrows(IllegalArgumentException.class,
                () -> new CurrencyTransfer(OPERATION, PLAYER, OTHER, -1, TIME));
    }

    @Test
    void closedRepositoryAnswersWithoutExceptionalFuture() throws Exception {
        var repository = SqliteCurrencyRepository.open(directory.resolve("currency.db"), WORKER);
        repository.close();
        assertEquals(StorageFailure.CLOSED, await(repository.apply(mutation(UUID.randomUUID(), 1))).failureOrNull());
    }

    @Test
    void closeCompletesAcceptedQueuedOperationsAsClosed() throws Exception {
        ThreadPoolExecutor executor = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(), runnable -> {
            Thread thread = new Thread(runnable, WORKER);
            thread.setDaemon(true);
            return thread;
        });
        CountDownLatch workerStarted = new CountDownLatch(1);
        CountDownLatch releaseWorker = new CountDownLatch(1);
        executor.execute(() -> {
            workerStarted.countDown();
            try {
                releaseWorker.await();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        assertTrue(workerStarted.await(5, TimeUnit.SECONDS));

        var repository = SqliteCurrencyRepository.open(directory.resolve("queued.db"), executor);
        var accepted = repository.apply(mutation(UUID.randomUUID(), 1));
        repository.close();

        assertTrue(accepted.isDone(), "close must answer every accepted queued future");
        assertEquals(StorageFailure.CLOSED, await(accepted).failureOrNull());
        releaseWorker.countDown();
    }

    @Test
    void reasonTotalsGroupTheLedgerByReasonInsideTheWindow() throws Exception {
        try (var repository = SqliteCurrencyRepository.open(directory.resolve("currency.db"), WORKER)) {
            await(repository.apply(new CurrencyMutation(UUID.randomUUID(), PLAYER, 100,
                    CurrencyReason.SHOP_SALE, null, TIME)));
            await(repository.apply(new CurrencyMutation(UUID.randomUUID(), PLAYER, 40,
                    CurrencyReason.SHOP_SALE, null, TIME.plusSeconds(60))));
            await(repository.apply(new CurrencyMutation(UUID.randomUUID(), PLAYER, -30,
                    CurrencyReason.TAX_CLAIM, null, TIME.plusSeconds(120))));
            await(repository.apply(new CurrencyMutation(UUID.randomUUID(), PLAYER, 7,
                    CurrencyReason.ADMIN_GRANT, null, TIME.minusSeconds(3600))));

            var inside = await(repository.reasonTotals(TIME)).valueOrNull();
            assertEquals(java.util.Map.of(CurrencyReason.SHOP_SALE.name(), 140L,
                    CurrencyReason.TAX_CLAIM.name(), -30L), totals(inside));
            var all = await(repository.reasonTotals(TIME.minusSeconds(7200))).valueOrNull();
            assertEquals(3, all.size(), "an older grant is included only in the wider window");
            assertEquals(117, await(repository.loadAll()).valueOrNull().balances().get(PLAYER),
                    "reading totals must not change a wallet");
        }
    }

    @Test
    void aSameDaySnapshotIsReplacedAndOlderDaysAreFilteredOut() throws Exception {
        try (var repository = SqliteCurrencyRepository.open(directory.resolve("currency.db"), WORKER)) {
            await(repository.recordPlayerDay(new CurrencyRepository.PlayerDay("2026-12-08", PLAYER, 100, 1200)));
            await(repository.recordPlayerDay(new CurrencyRepository.PlayerDay("2026-12-09", PLAYER, 300, 84000)));
            assertEquals(1, await(repository.recordPlayerDay(
                    new CurrencyRepository.PlayerDay("2026-12-09", PLAYER, 250, 90000))).valueOrNull().intValue());

            var sinceNinth = await(repository.playerDaysSince("2026-12-09")).valueOrNull();
            assertEquals(1, sinceNinth.size());
            assertEquals(250, sinceNinth.getFirst().balance());
            assertEquals(90_000, sinceNinth.getFirst().playTicks());

            var both = await(repository.playerDaysSince("2026-12-01")).valueOrNull();
            assertEquals(2, both.size());
            assertEquals(100, both.getFirst().balance());
            assertEquals(0, await(repository.loadAll()).valueOrNull().balances().getOrDefault(PLAYER, 0L),
                    "a snapshot write must not create or change a wallet");
        }
    }

    private static java.util.Map<String, Long> totals(
            java.util.List<com.dave.nusacore.core.currency.CurrencyRepository.ReasonTotal> totals) {
        var map = new java.util.TreeMap<String, Long>();
        for (var total : totals) map.put(total.reason(), total.total());
        return map;
    }

    private static CurrencyMutation mutation(UUID operation, long delta) {
        return new CurrencyMutation(operation, PLAYER, delta, CurrencyReason.ADMIN_GRANT, "test", TIME);
    }

    private static <T> StorageResult<T> await(java.util.concurrent.CompletableFuture<StorageResult<T>> future)
            throws Exception {
        try {
            return future.get(15, TimeUnit.SECONDS);
        } catch (ExecutionException unexpected) {
            throw new AssertionError("currency storage completed exceptionally", unexpected.getCause());
        }
    }
}
