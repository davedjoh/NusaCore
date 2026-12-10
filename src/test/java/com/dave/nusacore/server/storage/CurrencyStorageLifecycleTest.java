package com.dave.nusacore.server.storage;

import com.dave.nusacore.core.currency.CurrencyRepository;
import com.dave.nusacore.core.storage.StorageFailure;
import com.dave.nusacore.core.storage.StorageResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class CurrencyStorageLifecycleTest {
    @TempDir
    Path directory;

    @AfterEach
    void cleanUp() {
        CurrencyStorageLifecycle.opener = CurrencyStorageOpener.sqlite();
        CurrencyStorageLifecycle.close();
    }

    @Test
    void storageIsUnavailableUntilInitialLoadCompletes() {
        ControlledRepository repository = new ControlledRepository();
        CurrencyStorageLifecycle.opener = (path, worker, delivery) ->
                new CurrencyStorageSession(path, repository, repository.opened, delivery);

        CurrencyStorageSession session = CurrencyStorageLifecycle.start(directory.resolve("wallet.db"), Runnable::run);

        assertNotNull(session);
        assertFalse(CurrencyStorageLifecycle.ready());
        assertTrue(CurrencyStorageLifecycle.service().orElseThrow().balance(java.util.UUID.randomUUID()).isEmpty());

        repository.opened.complete(StorageResult.success(directory.resolve("wallet.db")));
        assertTrue(CurrencyStorageLifecycle.ready());
        assertEquals(0, CurrencyStorageLifecycle.service().orElseThrow()
                .balance(java.util.UUID.randomUUID()).orElseThrow());
    }

    @Test
    void loadFailureFailsClosedAndReapsTheWorker() throws Exception {
        ControlledRepository repository = new ControlledRepository();
        CurrencyStorageLifecycle.opener = (path, worker, delivery) ->
                new CurrencyStorageSession(path, repository, repository.opened, delivery);
        CurrencyStorageSession session = CurrencyStorageLifecycle.start(directory.resolve("failed.db"), Runnable::run);

        repository.opened.complete(StorageResult.failure(StorageFailure.FAILURE, "open failed"));
        assertTrue(repository.closed.await(5, TimeUnit.SECONDS));
        assertFalse(session.ready());
        assertTrue(CurrencyStorageLifecycle.service().orElseThrow()
                .balance(java.util.UUID.randomUUID()).isEmpty());
    }

    @Test
    void exceptionalLoadFailsClosedWithoutReportingFailureAgain() throws Exception {
        ExceptionalLoadRepository repository = new ExceptionalLoadRepository();
        CurrencyStorageLifecycle.opener = (path, worker, delivery) ->
                new CurrencyStorageSession(path, repository, repository.opened, delivery);

        CurrencyStorageSession session = CurrencyStorageLifecycle.start(directory.resolve("exception.db"), Runnable::run);

        assertNotNull(session);
        assertTrue(repository.closed.await(5, TimeUnit.SECONDS));
        assertFalse(session.ready());
        assertTrue(session.service().unavailable());
        assertTrue(session.service().balance(java.util.UUID.randomUUID()).isEmpty());
    }

    @Test
    void replacingStaleSessionDoesNotWaitForItsClose() throws Exception {
        BlockingCloseRepository stale = new BlockingCloseRepository();
        CurrencyStorageLifecycle.opener = (path, worker, delivery) ->
                new CurrencyStorageSession(path, stale, stale.opened, delivery);
        CurrencyStorageLifecycle.start(directory.resolve("stale.db"), Runnable::run);

        ControlledRepository replacement = new ControlledRepository();
        CurrencyStorageLifecycle.opener = (path, worker, delivery) ->
                new CurrencyStorageSession(path, replacement, replacement.opened, delivery);
        long started = System.nanoTime();
        CurrencyStorageSession next = CurrencyStorageLifecycle.start(directory.resolve("next.db"), Runnable::run);
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);

        assertNotNull(next);
        assertTrue(elapsedMillis < 1_000, "SERVER_STARTING waited " + elapsedMillis + " ms for old storage");
        assertTrue(stale.closeStarted.await(5, TimeUnit.SECONDS));
        stale.allowClose.countDown();
    }

    @Test
    void productionOpenerCreatesAndLoadsDatabaseOffCallerThread() throws Exception {
        Path database = directory.resolve("nested").resolve("data").resolve("nusacore-currency.db");
        CurrencyStorageLifecycle.opener = CurrencyStorageOpener.sqlite();

        CurrencyStorageSession session = CurrencyStorageLifecycle.start(database, Runnable::run);
        assertNotNull(session);
        assertTrue(session.load().get(15, TimeUnit.SECONDS).ok());
        assertTrue(session.ready());
        assertTrue(Files.isRegularFile(database));
    }

    private static class ControlledRepository implements CurrencyRepository {
        final CompletableFuture<StorageResult<Path>> opened = new CompletableFuture<>();
        final CountDownLatch closed = new CountDownLatch(1);

        @Override
        public CompletableFuture<StorageResult<CurrencySnapshot>> loadAll() {
            return opened.thenApply(result -> result.failed()
                    ? StorageResult.failure(result.failureOrNull(), result.detail())
                    : StorageResult.success(new CurrencySnapshot(Map.of(), List.of())));
        }

        @Override
        public CompletableFuture<StorageResult<com.dave.nusacore.core.currency.CurrencyMutationResult>> apply(
                com.dave.nusacore.core.currency.CurrencyMutation mutation) {
            return CompletableFuture.completedFuture(StorageResult.failure(StorageFailure.NOT_READY));
        }

        @Override
        public CompletableFuture<StorageResult<com.dave.nusacore.core.currency.CurrencyTransferResult>> transfer(
                com.dave.nusacore.core.currency.CurrencyTransfer transfer) {
            return CompletableFuture.completedFuture(StorageResult.failure(StorageFailure.NOT_READY));
        }

        @Override
        public CompletableFuture<StorageResult<java.util.List<
                com.dave.nusacore.core.currency.CurrencyRepository.ReasonTotal>>> reasonTotals(
                java.time.Instant since) {
            return CompletableFuture.completedFuture(StorageResult.success(java.util.List.of()));
        }

        @Override
        public CompletableFuture<StorageResult<Integer>> recordPlayerDay(
                com.dave.nusacore.core.currency.CurrencyRepository.PlayerDay row) {
            return CompletableFuture.completedFuture(StorageResult.success(1));
        }

        @Override
        public CompletableFuture<StorageResult<java.util.List<
                com.dave.nusacore.core.currency.CurrencyRepository.PlayerDay>>> playerDaysSince(String day) {
            return CompletableFuture.completedFuture(StorageResult.success(java.util.List.of()));
        }

        @Override
        public void close() { closed.countDown(); }
    }

    private static final class BlockingCloseRepository extends ControlledRepository {
        final CountDownLatch closeStarted = new CountDownLatch(1);
        final CountDownLatch allowClose = new CountDownLatch(1);

        @Override
        public void close() {
            closeStarted.countDown();
            try {
                allowClose.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static final class ExceptionalLoadRepository extends ControlledRepository {
        @Override
        public CompletableFuture<StorageResult<CurrencySnapshot>> loadAll() {
            return CompletableFuture.failedFuture(new IllegalStateException("load failed"));
        }
    }
}
