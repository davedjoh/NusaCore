package com.dave.nusacore.core.horse;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The horse cap, exercised without a game or a roster.
 *
 * <p>These are the rules GQ-073 implies: no cap means nobody is counted, a player under the cap is allowed, and a
 * player at the cap is refused rather than allowed to exceed it by one.
 */
class HorseCapRulesTest {

    @Test
    void anUnconfiguredPolicyCountsNobodyRatherThanAllowing() {
        HorseCapPolicy free = HorseCapPolicy.none();

        assertFalse(free.capped());
        assertEquals(HorseCapRules.Decision.UNCAPPED, HorseCapRules.decide(free, 0),
                "uncapped and allowed are different answers, so a caller never reports a cap it did not apply");
        assertEquals(HorseCapRules.Decision.UNCAPPED, HorseCapRules.decide(free, 999));
    }

    @Test
    void aPlayerUnderTheCapMayTakeOneMore() {
        HorseCapPolicy two = new HorseCapPolicy(2);

        assertEquals(HorseCapRules.Decision.ALLOW, HorseCapRules.decide(two, 0));
        assertEquals(HorseCapRules.Decision.ALLOW, HorseCapRules.decide(two, 1));
    }

    @Test
    void aPlayerAtTheCapIsRefused() {
        HorseCapPolicy two = new HorseCapPolicy(2);

        HorseCapRules.Decision decision = HorseCapRules.decide(two, 2);
        assertEquals(HorseCapRules.Decision.FULL, decision);
        assertFalse(decision.allowed());
    }

    @Test
    void aPlayerOverTheCapStaysRefused() {
        assertEquals(HorseCapRules.Decision.FULL, HorseCapRules.decide(new HorseCapPolicy(2), 3),
                "a roster that already exceeds the cap must not become a way back in");
    }

    @Test
    void aZeroCapIsAConfiguredValueThatEnforcesNothing() {
        HorseCapPolicy zero = new HorseCapPolicy(0);

        assertFalse(zero.capped());
        assertEquals(HorseCapRules.Decision.UNCAPPED, HorseCapRules.decide(zero, 5));
    }

    @Test
    void aPolicyRejectsANegativeOrAbsurdCap() {
        assertThrows(IllegalArgumentException.class, () -> new HorseCapPolicy(-1));
        assertThrows(IllegalArgumentException.class, () -> new HorseCapPolicy(HorseCapPolicy.MAX_CAP + 1));
    }

    @Test
    void configParsesACapAndTreatsAMissingOneAsUncapped() {
        assertEquals(new HorseCapPolicy(2), HorseCapConfig.parse("{\"maxHorses\":2}").policy().orElseThrow());
        assertTrue(HorseCapConfig.parse("{}").policy().isEmpty());
        assertTrue(HorseCapConfig.parse("{\"maxHorses\":null}").policy().isEmpty());
        assertFalse(HorseCapConfig.parse("{}").complete());
        assertTrue(HorseCapConfig.parse("{\"maxHorses\":0}").complete(),
                "a zero is a deliberate value, so it must be distinguishable from a missing key");
        assertFalse(HorseCapConfig.parse("{\"maxHorses\":0}").policy().orElseThrow().capped());
    }
}
