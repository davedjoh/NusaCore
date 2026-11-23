package com.dave.nusacore.core.transport;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;

/**
 * The transport licence settings a server owner has to supply.
 *
 * <p>No price has a default, for the same reason the guild and tax prices have none. An incomplete file disables
 * {@code /transport register} with a message naming the missing key, rather than inventing a number.
 *
 * <p>Fields:
 * <ul>
 *   <li>{@code licensePrice} - Scrip charged once per animal.</li>
 *   <li>{@code maxPerPlayer} - optional cap; absent means no cap.</li>
 * </ul>
 */
public record TransportConfig(OptionalLong licensePrice, OptionalInt maxPerPlayer) {

    public TransportConfig {
        Objects.requireNonNull(licensePrice, "licensePrice");
        Objects.requireNonNull(maxPerPlayer, "maxPerPlayer");
        licensePrice.ifPresent(value -> {
            if (!TransportPolicy.validPrice(value)) {
                throw new IllegalArgumentException("licensePrice must be between 0 and "
                        + TransportPolicy.MAX_PRICE);
            }
        });
        maxPerPlayer.ifPresent(value -> {
            if (!TransportPolicy.validCap(value)) {
                throw new IllegalArgumentException("maxPerPlayer must be between 0 and "
                        + TransportPolicy.MAX_CAP);
            }
        });
    }

    /** Nothing configured. */
    public static TransportConfig unconfigured() {
        return new TransportConfig(OptionalLong.empty(), OptionalInt.empty());
    }

    /** The policy, or empty when the price is missing. */
    public Optional<TransportPolicy> policy() {
        if (licensePrice.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new TransportPolicy(
                licensePrice.getAsLong(),
                maxPerPlayer.orElse(0)));
    }

    /** True when the price is present. */
    public boolean complete() {
        return policy().isPresent();
    }

    /** The key that is missing, for a setup message that names the actual gap. */
    public String firstMissingKey() {
        return licensePrice.isEmpty() ? "licensePrice" : "";
    }

    /** Parses the config file body. */
    public static TransportConfig parse(String json) {
        JsonObject object = JsonParser.parseString(json).getAsJsonObject();
        return new TransportConfig(optionalLong(object, "licensePrice"), optionalInt(object, "maxPerPlayer"));
    }

    private static OptionalLong optionalLong(JsonObject object, String name) {
        JsonElement element = object.get(name);
        if (element == null || element.isJsonNull()) {
            return OptionalLong.empty();
        }
        return OptionalLong.of(element.getAsLong());
    }

    private static OptionalInt optionalInt(JsonObject object, String name) {
        JsonElement element = object.get(name);
        if (element == null || element.isJsonNull()) {
            return OptionalInt.empty();
        }
        return OptionalInt.of(element.getAsInt());
    }
}
