package com.dave.nusacore.core.revival;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;

/**
 * The revival fee settings a server owner has to supply.
 *
 * <p>One value, no default, for the same reason the guild, tax, and transport prices have none: GQ-072 settles that
 * revival is charged and not how much.
 */
public record RevivalConfig(OptionalLong revivalPrice) {

    public RevivalConfig {
        Objects.requireNonNull(revivalPrice, "revivalPrice");
        revivalPrice.ifPresent(value -> {
            if (!RevivalPolicy.validPrice(value)) {
                throw new IllegalArgumentException("revivalPrice must be between 0 and "
                        + RevivalPolicy.MAX_PRICE);
            }
        });
    }

    /** Nothing configured, so revival is free. */
    public static RevivalConfig unconfigured() {
        return new RevivalConfig(OptionalLong.empty());
    }

    /** The policy, or empty when the price is missing. */
    public Optional<RevivalPolicy> policy() {
        return revivalPrice.isEmpty()
                ? Optional.empty()
                : Optional.of(new RevivalPolicy(revivalPrice.getAsLong()));
    }

    /** True when a price is present. */
    public boolean complete() {
        return revivalPrice.isPresent();
    }

    /** Parses the config file body. */
    public static RevivalConfig parse(String json) {
        JsonObject object = JsonParser.parseString(json).getAsJsonObject();
        JsonElement element = object.get("revivalPrice");
        if (element == null || element.isJsonNull()) {
            return unconfigured();
        }
        return new RevivalConfig(OptionalLong.of(element.getAsLong()));
    }
}
