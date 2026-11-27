package com.dave.nusacore.core.tax;

import com.dave.nusacore.core.claim.ClaimKey;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The invoice lifecycle: when it is issued, when it is late, when it suspends, and when it stops paying twice.
 *
 * <p>These are the rules GQ-058, GQ-059, GQ-047, GQ-048 and GQ-053 name, expressed as functions a test can call.
 */
class TaxRulesTest {
    private static final Instant CREATED = Instant.parse("2026-01-01T00:00:00Z");
    private static final UUID PAYER = UUID.fromString("11111111-1111-1111-1111-111111111111");

    private static TaxInvoice invoice(long principal, long paid, Instant issued, Instant due) {
        return new TaxInvoice(UUID.randomUUID(), TaxKind.ASSET, "minecraft:overworld@0,0", PAYER, 1,
                principal, paid, issued, due);
    }

    @Test
    void nothingIsOwedBeforeTheFirstFullCycle() {
        assertEquals(0, TaxRules.cycleAt(CREATED, CREATED));
        assertEquals(0, TaxRules.cycleAt(CREATED, CREATED.plus(Duration.ofDays(29))));
        assertEquals(1, TaxRules.cycleAt(CREATED, CREATED.plus(TaxRules.CYCLE)));
        assertEquals(2, TaxRules.cycleAt(CREATED, CREATED.plus(TaxRules.CYCLE.multipliedBy(2))));
        assertEquals(3, TaxRules.cycleAt(CREATED, CREATED.plus(Duration.ofDays(95))));
    }

    @Test
    void theFirstInvoiceIsIssuedOneCycleAfterCreation() {
        assertEquals(CREATED.plus(Duration.ofDays(30)), TaxRules.issueAt(CREATED, 1));
        assertEquals(CREATED.plus(Duration.ofDays(60)), TaxRules.issueAt(CREATED, 2));
    }

    @Test
    void statusFollowsDueThenGrace() {
        Instant due = Instant.parse("2026-02-01T00:00:00Z");
        TaxInvoice open = invoice(500, 0, due, due);

        assertEquals(TaxStatus.PENDING, open.statusAt(due.minus(Duration.ofDays(1))));
        assertEquals(TaxStatus.PAST_DUE, open.statusAt(due));
        assertEquals(TaxStatus.PAST_DUE, open.statusAt(due.plus(Duration.ofDays(2))));
        assertEquals(TaxStatus.OVERDUE, open.statusAt(due.plus(TaxRules.GRACE)));
        assertEquals(TaxStatus.OVERDUE, open.statusAt(due.plus(Duration.ofDays(90))));
    }

    @Test
    void aPartialPaymentDoesNotExtendGrace() {
        Instant due = Instant.parse("2026-02-01T00:00:00Z");
        TaxInvoice partial = invoice(500, 100, due, due);

        assertEquals(TaxStatus.PAST_DUE, partial.statusAt(due.plus(Duration.ofDays(2))));
        assertEquals(TaxStatus.OVERDUE, partial.statusAt(due.plus(TaxRules.GRACE)),
                "GQ-059: paying a little does not buy more time");
    }

    @Test
    void aSettledInvoiceIsPaidAtAnyInstant() {
        Instant due = Instant.parse("2026-02-01T00:00:00Z");
        TaxInvoice paid = invoice(500, 500, due, due);
        assertEquals(TaxStatus.PAID, paid.statusAt(due.plus(Duration.ofDays(365))));
        assertEquals(0, paid.outstanding());
        assertTrue(paid.settled());
    }

    @Test
    void aClaimSuspendsOnlyWhenAnInvoiceIsOverdue() {
        Instant due = Instant.parse("2026-02-01T00:00:00Z");
        TaxInvoice open = invoice(500, 0, due, due);

        assertFalse(TaxRules.suspended(List.of(open), due.plus(Duration.ofDays(2))),
                "grace has not expired yet");
        assertTrue(TaxRules.suspended(List.of(open), due.plus(TaxRules.GRACE)),
                "GQ-047: arrears remaining after grace suspend the claim");
        assertFalse(TaxRules.suspended(List.of(invoice(500, 500, due, due)), due.plus(Duration.ofDays(90))),
                "GQ-048: a settled invoice never suspends");
    }

    @Test
    void arrearsAddUpAcrossInvoices() {
        Instant due = Instant.parse("2026-02-01T00:00:00Z");
        assertEquals(700, TaxRules.arrears(List.of(
                invoice(500, 0, due, due),
                invoice(200, 0, due, due),
                invoice(300, 300, due, due))));
    }

    @Test
    void aPaymentOperationIdDependsOnTheRunningTotal() {
        UUID id = UUID.randomUUID();
        assertEquals(TaxRules.paymentOperationId(id, 100), TaxRules.paymentOperationId(id, 100),
                "a retry of the same payment produces the same id");
        assertNotEquals(TaxRules.paymentOperationId(id, 100), TaxRules.paymentOperationId(id, 200),
                "a genuinely different payment produces a different id");
    }

    @Test
    void aClaimObjectKeyRoundTrips() {
        String key = TaxRules.objectKey("minecraft:overworld", -3, 7);
        assertEquals("minecraft:overworld@-3,7", key);

        ClaimKey parsed = TaxState.parseClaimKey(key);
        assertNotNull(parsed);
        assertEquals("minecraft:overworld", parsed.dimension());
        assertEquals(-3, parsed.chunkX());
        assertEquals(7, parsed.chunkZ());
    }

    @Test
    void aMalformedObjectKeyIsNotAClaim() {
        assertNull(TaxState.parseClaimKey(null));
        assertNull(TaxState.parseClaimKey(""));
        assertNull(TaxState.parseClaimKey("no-at-sign"));
        assertNull(TaxState.parseClaimKey("minecraft:overworld@"));
        assertNull(TaxState.parseClaimKey("minecraft:overworld@1"));
        assertNull(TaxState.parseClaimKey("minecraft:overworld@a,b"));
        assertNull(TaxState.parseClaimKey("NOT A DIMENSION@1,2"));
    }

    @Test
    void onlyAssetInvoicesSuspendAClaim() {
        Instant due = Instant.parse("2026-02-01T00:00:00Z");
        Instant late = due.plus(TaxRules.GRACE);
        TaxInvoice clan = new TaxInvoice(UUID.randomUUID(), TaxKind.CLAN,
                "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa", PAYER, 1, 500, 0, due, due);

        TaxState state = TaxState.of(List.of(clan), Set.of());
        assertTrue(state.suspendedClaimKeys(late).isEmpty(),
                "GQ-053: a clan in arrears stays usable");
    }

    @Test
    void anOverdueAssetInvoiceSuspendsExactlyItsOwnClaim() {
        Instant due = Instant.parse("2026-02-01T00:00:00Z");
        Instant late = due.plus(TaxRules.GRACE);
        TaxInvoice first = new TaxInvoice(UUID.randomUUID(), TaxKind.ASSET,
                "minecraft:overworld@0,0", PAYER, 1, 500, 0, due, due);
        TaxInvoice second = new TaxInvoice(UUID.randomUUID(), TaxKind.ASSET,
                "minecraft:overworld@1,0", PAYER, 1, 500, 500, due, due);

        TaxState state = TaxState.of(List.of(first, second), Set.of());
        Set<ClaimKey> suspended = state.suspendedClaimKeys(late);

        assertEquals(1, suspended.size());
        assertTrue(suspended.contains(ClaimKey.fromChunk("minecraft:overworld", 0, 0)));
        assertFalse(suspended.contains(ClaimKey.fromChunk("minecraft:overworld", 1, 0)));
    }
}
