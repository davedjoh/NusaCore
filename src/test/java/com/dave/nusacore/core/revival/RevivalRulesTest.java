package com.dave.nusacore.core.revival;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The revival fee decision, exercised without a game or a wallet.
 *
 * <p>These are the rules GQ-072 implies: a free policy passes through untouched, an unaffordable revival is refused
 * before anything happens, and an affordable one is charged exactly once.
 */
class RevivalRulesTest {

    @Test
    void anUnpricedPolicyMakesRevivalFreeRatherThanZeroCharged() {
        RevivalPolicy free = RevivalPolicy.none();

        assertTrue(free.free());
        assertFalse(free.priced());
        assertEquals(RevivalRules.Decision.FREE, RevivalRules.decide(free, 0),
                "free and allowed are different answers, so the caller never charges a zero amount");
    }

    @Test
    void anEmptyWalletCannotRevive() {
        assertEquals(RevivalRules.Decision.INSUFFICIENT,
                RevivalRules.decide(new RevivalPolicy(200), 0));
        assertEquals(RevivalRules.Decision.INSUFFICIENT,
                RevivalRules.decide(new RevivalPolicy(200), 199));
    }

    @Test
    void exactlyThePriceIsEnough() {
        RevivalRules.Decision decision = RevivalRules.decide(new RevivalPolicy(200), 200);

        assertEquals(RevivalRules.Decision.ALLOW, decision);
        assertTrue(decision.allowed());
        assertTrue(decision.charges());
    }

    @Test
    void moreThanThePriceIsEnoughAndOnlyThePriceIsCharged() {
        RevivalRules.Decision decision = RevivalRules.decide(new RevivalPolicy(200), 5_000);

        assertEquals(RevivalRules.Decision.ALLOW, decision);
        assertEquals(200, new RevivalPolicy(200).revivalPrice(), "the policy names the charge, not the balance");
    }

    @Test
    void aRefusedDecisionIsNotAllowedAndDoesNotCharge() {
        RevivalRules.Decision decision = RevivalRules.decide(new RevivalPolicy(200), 10);

        assertFalse(decision.allowed());
        assertFalse(decision.charges());
    }

    @Test
    void aFreeDecisionIsAllowedButDoesNotCharge() {
        RevivalRules.Decision decision = RevivalRules.decide(RevivalPolicy.none(), 0);

        assertTrue(decision.allowed());
        assertFalse(decision.charges());
    }

    @Test
    void aPolicyRejectsANegativeOrAbsurdPrice() {
        assertThrows(IllegalArgumentException.class, () -> new RevivalPolicy(-1));
        assertThrows(IllegalArgumentException.class,
                () -> new RevivalPolicy(RevivalPolicy.MAX_PRICE + 1));
    }

    @Test
    void configParsesAPriceAndTreatsAMissingOneAsFree() {
        assertEquals(new RevivalPolicy(350), RevivalConfig.parse("{\"revivalPrice\":350}")
                .policy().orElseThrow());
        assertTrue(RevivalConfig.parse("{}").policy().isEmpty());
        assertTrue(RevivalConfig.parse("{\"revivalPrice\":null}").policy().isEmpty());
        assertFalse(RevivalConfig.parse("{}").complete());
        assertTrue(RevivalConfig.parse("{\"revivalPrice\":0}").complete());
    }
}
