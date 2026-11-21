package com.dave.nusacore.core.storage.sqlite;

import com.dave.nusacore.core.currency.CurrencyMutation;
import com.dave.nusacore.core.currency.CurrencyMutationResult;
import com.dave.nusacore.core.currency.CurrencyReason;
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
