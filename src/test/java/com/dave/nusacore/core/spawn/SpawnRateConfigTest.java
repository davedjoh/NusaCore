package com.dave.nusacore.core.spawn;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The spawn-rate rules, exercised without a server.
 *
 * <p>What matters here is the fail-open direction: a file that names nothing must behave exactly like vanilla, and a
 * value that is out of range must be rejected rather than silently clamped, because a clamped cap of 0 would wipe out
 * a category and read as "it just stopped spawning".
 */
class SpawnRateConfigTest {

    @Test
    void anEmptyFileIsVanillaRatherThanNothing() {
        SpawnRateConfig config = SpawnRateConfig.parse("{}");

        assertTrue(config.inert());
        assertEquals(1.0, config.globalChance());
        assertEquals(1.0, config.chanceFor("monster"), "an unnamed category must keep every attempt");
        assertEquals(70, config.capFor("monster", 70), "an unnamed category must keep the vanilla cap");
    }

    @Test
    void aGlobalChanceScalesEveryCategory() {
        SpawnRateConfig config = SpawnRateConfig.parse("{\"globalChance\":0.4}");

        assertEquals(0.4, config.chanceFor("monster"), 1e-9);
        assertEquals(0.4, config.chanceFor("creature"), 1e-9);
        assertFalse(config.inert());
    }

    @Test
    void aCategoryChanceMultipliesTheGlobalOne() {
        SpawnRateConfig config = SpawnRateConfig.parse(
                "{\"globalChance\":0.5,\"categoryChance\":{\"monster\":0.5}}");

        assertEquals(0.25, config.chanceFor("monster"), 1e-9, "monsters get both dials");
        assertEquals(0.5, config.chanceFor("creature"), 1e-9, "an unnamed category gets only the global dial");
    }

    @Test
    void aCapOverridesOnlyTheNamedCategory() {
        SpawnRateConfig config = SpawnRateConfig.parse("{\"maxPerChunk\":{\"monster\":24}}");

        assertEquals(24, config.capFor("monster", 70));
        assertEquals(10, config.capFor("water_creature", 10));
    }

    @Test
    void valuesOutsideTheirRangeAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> SpawnRateConfig.parse("{\"globalChance\":1.5}"));
        assertThrows(IllegalArgumentException.class, () -> SpawnRateConfig.parse("{\"globalChance\":-0.1}"));
        assertThrows(IllegalArgumentException.class,
                () -> SpawnRateConfig.parse("{\"categoryChance\":{\"monster\":2.0}}"));
        assertThrows(IllegalArgumentException.class,
                () -> SpawnRateConfig.parse("{\"maxPerChunk\":{\"monster\":0}}"),
                "a zero cap would empty a category; the owner must say 1 or leave it out");
        assertThrows(IllegalArgumentException.class,
                () -> SpawnRateConfig.parse("{\"maxPerChunk\":{\"monster\":"
                        + (SpawnRateConfig.MAX_PER_CHUNK_CAP + 1) + "}}"));
    }

    @Test
    void aCategoryChanceOfZeroIsAllowedAndMeansNever() {
        SpawnRate.install(SpawnRateConfig.parse("{\"categoryChance\":{\"water_ambient\":0.0}}"));
        try {
            assertEquals(0.0, SpawnRate.config().chanceFor("water_ambient"), 1e-9);
            assertTrue(SpawnRate.refused("water_ambient", 0.0),
                    "a zero chance must refuse the very first roll, not almost all of them");
        } finally {
            SpawnRate.clear();
        }
    }

    @Test
    void theHolderFallsBackToVanillaAndFollowsTheInstall() {
        SpawnRate.install(null);
        assertTrue(SpawnRate.config().inert());
        assertFalse(SpawnRate.refused("monster", 0.99), "vanilla refuses nothing");

        SpawnRate.install(SpawnRateConfig.parse("{\"globalChance\":0.3}"));
        assertFalse(SpawnRate.refused("monster", 0.29));
        assertTrue(SpawnRate.refused("monster", 0.3), "the boundary roll is refused, matching a [0, 1) draw");
        assertTrue(SpawnRate.refused("monster", 0.9));

        SpawnRate.clear();
        assertTrue(SpawnRate.config().inert(), "a stopped server must not keep the previous run's numbers");
    }

    @Test
    void theDescribeLineNamesTheNumbersAnOwnerSet() {
        SpawnRate.install(SpawnRateConfig.parse(
                "{\"globalChance\":0.5,\"maxPerChunk\":{\"monster\":30}}"));
        try {
            String line = SpawnRate.describe();
            assertTrue(line.contains("0.5"), line);
            assertTrue(line.contains("monster=30"), line);
        } finally {
            SpawnRate.clear();
        }
    }

    @Test
    void everySerialisedCategoryNameIsTheOneVanillaUses() {
        // These are the names MobCategory.getSerializedName returns in 1.21.1. A config keyed on anything else would
        // parse, validate, and then never match a category, which reads as "the setting did nothing".
        assertEquals(Map.of(), SpawnRateConfig.parse("{}").maxPerChunk());
        for (String name : new String[] {"monster", "creature", "ambient", "axolotls",
                "underground_water_creature", "water_creature", "water_ambient", "misc"}) {
            SpawnRateConfig config = SpawnRateConfig.parse("{\"categoryChance\":{\"" + name + "\":0.5}}");
            assertEquals(0.5, config.chanceFor(name), 1e-9, "category name must round-trip: " + name);
        }
    }
}
