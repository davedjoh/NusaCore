package com.dave.nusacore.core.currency;

import com.dave.nusacore.core.storage.StorageResult;
import com.dave.nusacore.core.storage.sqlite.SqliteCurrencyRepository;
import com.dave.nusacore.core.storage.sqlite.SqliteDataSourceFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import com.dave.nusacore.core.storage.StorageFailure;

import static org.junit.jupiter.api.Assertions.*;

class CurrencyServiceTest {
    private static final UUID PLAYER = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private static final UUID OPERATION = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");

    @TempDir
    Path directory;

    @Test
    void readsAreUnavailableUntilLoadAndCacheUpdatesOnlyAfterDurableOutcome() {
        var repository = new FakeRepository();
        var tasks = new java.util.concurrent.ConcurrentLinkedQueue<Runnable>();
        var service = new CurrencyService(repository, tasks::add);
        assertTrue(service.balance(PLAYER).isEmpty());
        repository.loaded.complete(StorageResult.success(new CurrencyRepository.CurrencySnapshot(Map.of(), List.of())));
        service.load();
        tasks.remove().run();
        assertEquals(0, service.balance(PLAYER).orElseThrow());
        repository.next = new CompletableFuture<>();
        var future = service.change(OPERATION, PLAYER, 25, CurrencyReason.ADMIN_GRANT, "test");
        assertTrue(repository.pendingMutation != null);
        repository.next.complete(StorageResult.success(new CurrencyMutationResult(
                CurrencyMutationResult.Status.APPLIED, OPERATION, PLAYER, 25, 0, 25)));
        assertEquals(0, service.balance(PLAYER).orElseThrow(), "cache waits for server-thread activation");
        tasks.remove().run();
        assertEquals(25, service.balance(PLAYER).orElseThrow());
        assertEquals(25, future.join().valueOrNull().balanceAfter());
    }

    @Test
    void repeatedChangeReplaysSemanticallyAndOldReplayDoesNotRollBackCache() {
        var repository = new FakeRepository();
        var tasks = new ConcurrentLinkedQueue<Runnable>();
        var service = new CurrencyService(repository, tasks::add);
        repository.loaded.complete(StorageResult.success(new CurrencyRepository.CurrencySnapshot(Map.of(), List.of())));
        service.load();
        tasks.remove().run();

        var first = service.change(OPERATION, PLAYER, 25, CurrencyReason.ADMIN_GRANT, "test");
        var applied = new CurrencyMutationResult(CurrencyMutationResult.Status.APPLIED, OPERATION, PLAYER, 25, 0, 25);
        repository.next.complete(StorageResult.success(applied));
        tasks.remove().run();
        assertEquals(CurrencyMutationResult.Status.APPLIED, first.join().valueOrNull().status());

        repository.next = new CompletableFuture<>();
        var replay = service.change(OPERATION, PLAYER, 25, CurrencyReason.ADMIN_GRANT, "test");
        repository.next.complete(StorageResult.success(new CurrencyMutationResult(
                CurrencyMutationResult.Status.REPLAYED, OPERATION, PLAYER, 25, 0, 25)));
        assertEquals(CurrencyMutationResult.Status.REPLAYED, replay.join().valueOrNull().status());
        assertEquals(25, service.balance(PLAYER).orElseThrow());

        repository.next = new CompletableFuture<>();
        UUID newerOperation = UUID.randomUUID();
        var newer = service.change(newerOperation, PLAYER, 10, CurrencyReason.ADMIN_GRANT, "newer");
        repository.next.complete(StorageResult.success(new CurrencyMutationResult(
                CurrencyMutationResult.Status.APPLIED, newerOperation, PLAYER, 10, 25, 35)));
        tasks.remove().run();
        assertEquals(35, newer.join().valueOrNull().balanceAfter());

        repository.next = new CompletableFuture<>();
        var oldReplay = service.change(OPERATION, PLAYER, 25, CurrencyReason.ADMIN_GRANT, "test");
        repository.next.complete(StorageResult.success(new CurrencyMutationResult(
                CurrencyMutationResult.Status.REPLAYED, OPERATION, PLAYER, 25, 0, 25)));
        assertEquals(CurrencyMutationResult.Status.REPLAYED, oldReplay.join().valueOrNull().status());
        assertEquals(35, service.balance(PLAYER).orElseThrow(), "replaying an old receipt must not roll back cache");
    }

    @Test
    void publicChangeReplaySurvivesRepositoryReopenAndKeepsFirstTimestamp() throws Exception {
        Path database = directory.resolve("service-replay.db");
        try (var repository = SqliteCurrencyRepository.open(database, "nusacore-currency-service-test")) {
            var service = new CurrencyService(repository, Runnable::run);
            var load = service.load();
            assertTrue(load.join().ok());
            var first = service.change(OPERATION, PLAYER, 25, CurrencyReason.ADMIN_GRANT, "service");
            assertEquals(CurrencyMutationResult.Status.APPLIED, first.join().valueOrNull().status());
            var replay = service.change(OPERATION, PLAYER, 25, CurrencyReason.ADMIN_GRANT, "service");
            assertEquals(CurrencyMutationResult.Status.REPLAYED, replay.join().valueOrNull().status());
            assertEquals(25, service.balance(PLAYER).orElseThrow());
            service.close();
        }

        try (var repository = SqliteCurrencyRepository.open(database, "nusacore-currency-service-test")) {
            var service = new CurrencyService(repository, Runnable::run);
            var load = service.load();
            assertTrue(load.join().ok());
            var replay = service.change(OPERATION, PLAYER, 25, CurrencyReason.ADMIN_GRANT, "service");
            assertEquals(CurrencyMutationResult.Status.REPLAYED, replay.join().valueOrNull().status());
            assertEquals(25, service.balance(PLAYER).orElseThrow());
            try (var connection = SqliteDataSourceFactory.create(database).getConnection();
                    var statement = connection.createStatement();
                    var rows = statement.executeQuery("SELECT COUNT(*), occurred_at FROM currency_transactions")) {
                assertTrue(rows.next());
                assertEquals(1, rows.getInt(1));
                assertNotEquals(Instant.now().toString(), rows.getString(2));
            }
            service.close();
        }
    }

    @Test
    void closeFencesQueuedLoadAndCompletesAcceptedLoadWithoutServerExecutor() {
        var repository = new FakeRepository();
        var tasks = new ConcurrentLinkedQueue<Runnable>();
        var service = new CurrencyService(repository, tasks::add);
        var load = service.load();
        repository.loaded.complete(StorageResult.success(new CurrencyRepository.CurrencySnapshot(
                Map.of(PLAYER, 25L), List.of())));

        service.close();

        assertTrue(load.isDone());
        assertEquals(StorageFailure.CLOSED, load.join().failureOrNull());
        assertFalse(service.ready());
        assertTrue(service.balance(PLAYER).isEmpty());
        assertEquals(StorageFailure.CLOSED, service.load().join().failureOrNull());
        assertEquals(StorageFailure.CLOSED,
                service.apply(new CurrencyMutation(OPERATION, PLAYER, 1, CurrencyReason.ADMIN_GRANT,
                        "closed", Instant.EPOCH)).join().failureOrNull());
        assertEquals(1, tasks.size(), "the pre-close activation may remain queued but must be fenced");
        tasks.remove().run();
        assertFalse(service.ready());
        assertTrue(service.balance(PLAYER).isEmpty());
    }

    @Test
    void closedServiceRejectsLoadAndMutationWithoutRepositoryCalls() {
        var repository = new FakeRepository();
        var service = new CurrencyService(repository, Runnable::run);
        service.close();
        var load = service.load();
        var change = service.change(OPERATION, PLAYER, 25, CurrencyReason.ADMIN_GRANT, "closed");
        assertEquals(StorageFailure.CLOSED, load.join().failureOrNull());
        assertEquals(StorageFailure.CLOSED, change.join().failureOrNull());
        assertEquals(0, repository.loadCalls);
        assertEquals(0, repository.applyCalls);
    }

    @Test
    void closeAfterDurableMutationBeforeActivationCompletesClosedWithoutPublishingCache() {
        var repository = new FakeRepository();
        var tasks = new ConcurrentLinkedQueue<Runnable>();
        var service = new CurrencyService(repository, tasks::add);
        repository.loaded.complete(StorageResult.success(new CurrencyRepository.CurrencySnapshot(Map.of(), List.of())));
        service.load();
        tasks.remove().run();
        repository.next = new CompletableFuture<>();
        var apply = service.change(OPERATION, PLAYER, 25, CurrencyReason.ADMIN_GRANT, "test");
        repository.next.complete(StorageResult.success(new CurrencyMutationResult(
                CurrencyMutationResult.Status.APPLIED, OPERATION, PLAYER, 25, 0, 25)));

        service.close();

        assertTrue(apply.isDone());
        assertEquals(StorageFailure.CLOSED, apply.join().failureOrNull());
        assertFalse(service.ready());
        assertTrue(service.balance(PLAYER).isEmpty());
        tasks.remove().run();
        assertFalse(service.ready());
        assertTrue(service.balance(PLAYER).isEmpty());
    }

    @Test
    void failedLoadCannotBeRevivedByAnotherDelayedLoadActivation() {
        var repository = new FakeRepository();
        var tasks = new ConcurrentLinkedQueue<Runnable>();
        var service = new CurrencyService(repository, tasks::add);
        var firstLoad = service.load();
        var delayedResult = new CompletableFuture<StorageResult<CurrencyRepository.CurrencySnapshot>>();
        repository.nextLoad = delayedResult;
        var delayedLoad = service.load();
        repository.loaded.complete(StorageResult.failure(StorageFailure.FAILURE, "unavailable"));
        assertEquals(StorageFailure.FAILURE, firstLoad.join().failureOrNull());
        assertFalse(delayedLoad.isDone(), "a load accepted before failure is pending repository response");
        delayedResult.complete(StorageResult.success(new CurrencyRepository.CurrencySnapshot(
                Map.of(PLAYER, 25L), List.of())));
        assertTrue(tasks.isEmpty(), "unavailable service must not schedule cache activation");
        assertEquals(StorageFailure.NOT_READY, delayedLoad.join().failureOrNull());
        assertEquals(0, tasks.size());
        assertFalse(service.ready());
        assertTrue(service.balance(PLAYER).isEmpty());
    }

    private static final class FakeRepository implements CurrencyRepository {
        final CompletableFuture<StorageResult<CurrencySnapshot>> loaded = new CompletableFuture<>();
        CompletableFuture<StorageResult<CurrencyMutationResult>> next = new CompletableFuture<>();
        CompletableFuture<StorageResult<CurrencyMutationResult>> pendingMutation;
        CompletableFuture<StorageResult<CurrencyRepository.CurrencySnapshot>> nextLoad;
        int loadCalls;
        int applyCalls;

        @Override public CompletableFuture<StorageResult<CurrencySnapshot>> loadAll() {
            loadCalls++;
            if (nextLoad == null) return loaded;
            var result = nextLoad;
            nextLoad = null;
            return result;
        }
        @Override public CompletableFuture<StorageResult<CurrencyMutationResult>> apply(CurrencyMutation mutation) {
            applyCalls++;
            pendingMutation = next;
            return next;
        }
        @Override public void close() { }
    }
}
