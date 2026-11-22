package com.dave.nusacore.core.guild;

import org.junit.jupiter.api.Test;

import java.util.OptionalInt;
import java.util.OptionalLong;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The guild settings document.
 *
 * <p>The important property is negative: a missing field stays missing, so a server that has not decided the price
 * cannot accidentally run with an invented one.
 */
class GuildConfigTest {

    @Test
    void aDocumentWithOnlyTheRequiredKeysEnablesCreationAndNothingElse() {
        GuildConfig config = GuildConfig.parse("""
                {"creationPrice": 500, "memberCap": 12}
                """);

        assertTrue(config.createEnabled());
        assertFalse(config.renameEnabled());
        assertFalse(config.describeEnabled());
        assertFalse(config.disbandEnabled());
        assertEquals(OptionalLong.of(500), config.creationPrice());
        assertEquals(OptionalInt.of(12), config.memberCap());
    }

    @Test
    void anEmptyDocumentIsUnconfiguredRatherThanZero() {
        GuildConfig config = GuildConfig.parse("{}");

        assertFalse(config.createEnabled());
        assertEquals(OptionalLong.empty(), config.creationPrice());
        assertEquals(OptionalInt.empty(), config.memberCap());
        assertEquals(GuildConfig.unconfigured(), config);
    }

    @Test
    void aFullDocumentRoundTrips() {
        GuildConfig config = new GuildConfig(OptionalLong.of(1_000), OptionalLong.of(200), OptionalLong.of(75),
                OptionalInt.of(40), OptionalInt.of(30));

        assertEquals(config, GuildConfig.parse(config.toJson()));
    }

    @Test
    void outOfRangeValuesAreRejectedInsteadOfClamped() {
        assertThrows(IllegalArgumentException.class,
                () -> GuildConfig.parse("{\"creationPrice\": -1}"));
        assertThrows(IllegalArgumentException.class,
                () -> GuildConfig.parse("{\"creationPrice\": " + (GuildConfig.MAX_PRICE + 1) + "}"));
        assertThrows(IllegalArgumentException.class,
                () -> GuildConfig.parse("{\"memberCap\": 1}"));
        assertThrows(IllegalArgumentException.class,
                () -> GuildConfig.parse("{\"memberCap\": " + (GuildConfig.MAX_MEMBER_CAP + 1) + "}"));
        assertThrows(IllegalArgumentException.class,
                () -> GuildConfig.parse("{\"disbandRefundPercent\": 100}"));
        assertThrows(IllegalArgumentException.class,
                () -> GuildConfig.parse("{\"creationPrice\": 1.5}"));
        assertThrows(IllegalArgumentException.class,
                () -> GuildConfig.parse("{\"creationPrice\": \"lots\"}"));
        assertThrows(IllegalArgumentException.class,
                () -> GuildConfig.parse("[]"));
    }

    @Test
    void aNullFieldIsTreatedAsAbsent() {
        GuildConfig config = GuildConfig.parse("{\"creationPrice\": null, \"memberCap\": 8}");
        assertEquals(OptionalLong.empty(), config.creationPrice());
        assertFalse(config.createEnabled(), "creation needs both the price and the cap");
    }
}
