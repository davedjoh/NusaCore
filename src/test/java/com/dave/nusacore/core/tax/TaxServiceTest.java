package com.dave.nusacore.core.tax;

import com.dave.nusacore.core.claim.ClaimKey;
import com.dave.nusacore.core.storage.StorageResult;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The tax service's per-claim projection, which is what the claim release guard asks.
 *
 * <p>It has to distinguish "this claim owes nothing" from "the tax view cannot answer": the first permits a release,
 * the second must not turn a missing economy view into a refused claim command.
 */
class TaxServiceTest {
    private static final UUID PAYER = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final Instant CREATED = Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant NOW = CREATED.plus(Duration.ofDays(31));
    private static final ClaimKey CLAIM = ClaimKey.fromChunk("minecraft:overworld", 2, 3);
    private static final ClaimKey OTHER_CLAIM = ClaimKey.fromChunk("minecraft:the_nether", 2, 3);

    @Test
    void arrearsForClaimCountsOnlyThatClaimsUnpaidInvoices() {
        TaxService service = loaded(
                invoice(CLAIM, 1_000, 400, NOW.minus(Duration.ofDays(4))),
                invoice(CLAIM, 500, 500, NOW.minus(Duration.ofDays(4))),
                invoice(CLAIM, 700, 0, NOW.plus(Duration.ofDays(5))),
                invoice(OTHER_CLAIM, 900, 0, NOW.minus(Duration.ofDays(4))));

        assertEquals(600, service.arrearsForClaim(CLAIM, NOW).orElseThrow(),
                "one overdue invoice still owes 600; the settled and not-yet-due ones are ignored");
        assertEquals(900, service.arrearsForClaim(OTHER_CLAIM, NOW).orElseThrow(),
                "the same chunk coordinates in another dimension are another claim");
    }

    @Test
    void anUnloadedTaxViewCannotAnswer() {
        TaxService service = new TaxService(
                new FakeRepository(TaxState.of(List.of(
                        invoice(CLAIM, 1_000, 0, NOW.minus(Duration.ofDays(4)))), List.of())),
                TaxPolicy::none,
                List::of,
                keys -> { },
                Clock.fixed(NOW, ZoneOffset.UTC));

        assertTrue(service.arrearsForClaim(CLAIM, NOW).isEmpty(),
                "empty means unknown, never a zero debt");
    }

    private static TaxService loaded(TaxInvoice... invoices) {
        TaxService service = new TaxService(
                new FakeRepository(TaxState.of(List.of(invoices), List.of())),
                TaxPolicy::none,
                List::of,
                keys -> { },
                Clock.fixed(NOW, ZoneOffset.UTC));
        assertTrue(service.load().join().ok());
        return service;
    }

    private static TaxInvoice invoice(ClaimKey key, long principal, long paid, Instant dueAt) {
        return new TaxInvoice(
                UUID.randomUUID(),
                TaxKind.ASSET,
                TaxRules.objectKey(key.dimension(), key.chunkX(), key.chunkZ()),
                PAYER,
                1,
                principal,
                paid,
                dueAt.minus(TaxRules.CYCLE),
                dueAt);
    }

    private record FakeRepository(TaxState state) implements TaxRepository {
        @Override
        public CompletableFuture<StorageResult<TaxSnapshot>> loadAll() {
            return CompletableFuture.completedFuture(
                    StorageResult.success(new TaxSnapshot(state, List.of())));
        }

        @Override
        public CompletableFuture<StorageResult<TaxApplyResult>> apply(TaxRequest request,
                List<TaxableObject> candidates, TaxPolicy policy) {
            throw new AssertionError("this test only reads the loaded view");
        }

        @Override
        public void close() {
        }
    }
}
