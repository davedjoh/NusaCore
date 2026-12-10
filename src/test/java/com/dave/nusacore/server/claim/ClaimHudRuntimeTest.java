package com.dave.nusacore.server.claim;

import com.dave.nusacore.core.claim.ClaimKey;
import com.dave.nusacore.core.claim.ClaimMenuView;
import com.dave.nusacore.core.claim.LandHudView;
import com.dave.nusacore.core.currency.CurrencyHudState;
import com.dave.nusacore.core.currency.CurrencyRepository;
import com.dave.nusacore.core.currency.CurrencyService;
import com.dave.nusacore.core.storage.StorageResult;
import com.dave.nusacore.network.ClaimHudPayload;
import com.dave.nusacore.network.ClaimMenuProtocol;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

class ClaimHudRuntimeTest {
    private static final UUID VIEWER = UUID.randomUUID();
    private static final UUID OTHER = UUID.randomUUID();
    private static final ClaimKey KEY = ClaimKey.fromChunk("minecraft:overworld", 2, -3);
    private static final LandHudView.Chip LAND = new LandHudView.Chip(ClaimMenuView.Status.WILDERNESS,
            "tidak diklaim", 0);

    @Test void stationaryCommittedBalanceChangePublishesOncePerSnapshot() {
        var runtime = new ClaimHudRuntime();
        var repository = new FakeRepository();
        var service = new CurrencyService(repository, Runnable::run);
        repository.loaded.complete(StorageResult.success(new CurrencyRepository.CurrencySnapshot(Map.of(VIEWER, 0L), List.of())));
        service.load().join();
        Supplier<ClaimHudPayload> snapshot = () -> ClaimHudRuntime.snapshot(KEY, LAND, VIEWER, true,
                () -> java.util.Optional.of(service));
        var sent = new java.util.ArrayList<ClaimHudPayload>();
        runtime.publish(VIEWER, true, snapshot, sent::add);
        runtime.publish(VIEWER, true, snapshot, sent::add);
        repository.nextMutation = new CompletableFuture<>();
        service.change(UUID.randomUUID(), VIEWER, 7, com.dave.nusacore.core.currency.CurrencyReason.ADMIN_GRANT, "test");
        runtime.publish(VIEWER, true, snapshot, sent::add);
        assertEquals(1, sent.size(), "a pending ledger write must not change the committed snapshot");
        repository.nextMutation.complete(StorageResult.success(new com.dave.nusacore.core.currency.CurrencyMutationResult(
                com.dave.nusacore.core.currency.CurrencyMutationResult.Status.APPLIED, UUID.randomUUID(), VIEWER, 7, 0, 7,
                1L)));
        runtime.publish(VIEWER, true, snapshot, sent::add);
        assertEquals(2, sent.size());
        assertEquals(7, sent.get(1).scripBalance());
    }

    @Test void denialDoesNotReadBalanceAndClearsOnceThenAllowsFreshAnswer() {
        var runtime = new ClaimHudRuntime();
        var sent = new java.util.ArrayList<ClaimHudPayload>();
        runtime.publish(VIEWER, true, () -> payload(CurrencyHudState.READY, 7), sent::add);
        runtime.publish(VIEWER, false, () -> { throw new AssertionError("denied viewer must not read"); }, sent::add);
        runtime.publish(VIEWER, false, () -> { throw new AssertionError("denied viewer must not read"); }, sent::add);
        runtime.publish(VIEWER, true, () -> payload(CurrencyHudState.HIDDEN, 0), sent::add);
        assertEquals(List.of(payload(CurrencyHudState.READY, 7), ClaimHudPayload.cleared(), payload(CurrencyHudState.HIDDEN, 0)), sent);
    }

    @Test void snapshotUsesOnlyViewerCacheAndDistinguishesZeroLoadingAndUnavailable() {
        var repository = new FakeRepository();
        var service = new CurrencyService(repository, Runnable::run);
        repository.loaded.complete(StorageResult.success(new CurrencyRepository.CurrencySnapshot(Map.of(VIEWER, 13L, OTHER, 29L), List.of())));
        service.load().join();
        assertEquals(CurrencyHudState.READY, ClaimHudRuntime.snapshot(KEY, LAND, VIEWER, true,
                () -> java.util.Optional.of(service)).currencyState());
        assertEquals(13, ClaimHudRuntime.snapshot(KEY, LAND, VIEWER, true,
                () -> java.util.Optional.of(service)).scripBalance());
        assertEquals(29, ClaimHudRuntime.snapshot(KEY, LAND, OTHER, true,
                () -> java.util.Optional.of(service)).scripBalance());
        assertEquals(CurrencyHudState.READY, ClaimHudRuntime.snapshot(KEY, LAND, UUID.randomUUID(), true,
                () -> java.util.Optional.of(service)).currencyState());
        assertEquals(CurrencyHudState.HIDDEN, ClaimHudRuntime.snapshot(KEY, LAND, VIEWER, false,
                () -> { throw new AssertionError("denied viewer must not read service"); }).currencyState());
        var loading = new CurrencyService(new FakeRepository(), Runnable::run);
        assertEquals(CurrencyHudState.LOADING, ClaimHudRuntime.snapshot(KEY, LAND, VIEWER, true,
                () -> java.util.Optional.of(loading)).currencyState());
        loading.markUnavailable();
        assertEquals(CurrencyHudState.UNAVAILABLE, ClaimHudRuntime.snapshot(KEY, LAND, VIEWER, true,
                () -> java.util.Optional.of(loading)).currencyState());
    }

    private static ClaimHudPayload payload(CurrencyHudState state, long balance) {
        return new ClaimHudPayload(ClaimMenuProtocol.SIDEBAR_PROTOCOL_VERSION, KEY.dimension(), KEY.chunkX(), KEY.chunkZ(),
                LAND.status(), LAND.detail(), LAND.ownedClaimCount(), state, state == CurrencyHudState.READY ? balance : 0L);
    }

    private static final class FakeRepository implements CurrencyRepository {
        final CompletableFuture<StorageResult<CurrencySnapshot>> loaded = new CompletableFuture<>();
        CompletableFuture<StorageResult<com.dave.nusacore.core.currency.CurrencyMutationResult>> nextMutation;
        @Override public CompletableFuture<StorageResult<CurrencySnapshot>> loadAll() { return loaded; }
        @Override public CompletableFuture<StorageResult<com.dave.nusacore.core.currency.CurrencyMutationResult>> apply(
                com.dave.nusacore.core.currency.CurrencyMutation mutation) {
            return nextMutation;
        }
        @Override public CompletableFuture<StorageResult<com.dave.nusacore.core.currency.CurrencyTransferResult>> transfer(
                com.dave.nusacore.core.currency.CurrencyTransfer transfer) {
            return CompletableFuture.completedFuture(StorageResult.failure(
                    com.dave.nusacore.core.storage.StorageFailure.FAILURE, "this fake does not implement transfers"));
        }
        @Override public CompletableFuture<StorageResult<java.util.List<
                com.dave.nusacore.core.currency.CurrencyRepository.ReasonTotal>>> reasonTotals(
                java.time.Instant since) {
            return CompletableFuture.completedFuture(StorageResult.success(java.util.List.of()));
        }
        @Override public CompletableFuture<StorageResult<Integer>> recordPlayerDay(
                com.dave.nusacore.core.currency.CurrencyRepository.PlayerDay row) {
            return CompletableFuture.completedFuture(StorageResult.success(1));
        }
        @Override public CompletableFuture<StorageResult<java.util.List<
                com.dave.nusacore.core.currency.CurrencyRepository.PlayerDay>>> playerDaysSince(String day) {
            return CompletableFuture.completedFuture(StorageResult.success(java.util.List.of()));
        }
        @Override public void close() { }
    }
}
