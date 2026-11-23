package com.dave.nusacore.core.horse;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * The horse cap settings a server owner has to supply.
 *
 * <p>One value, no default, for the same reason the guild, tax, revival, and transport prices have none: GQ-073 settles
 * that a cap exists and not how high it is.
 */
public record HorseCapConfig(OptionalInt maxHorses) {

    public HorseCapConfig {
        Objects.requireNonNull(maxHorses, "maxHorses");
        maxHorses.ifPresent(value -> {
            if (!HorseCapPolicy.validCap(value)) {
                throw new IllegalArgumentException("maxHorses must be between 0 and "
                        + HorseCapPolicy.MAX_CAP);
            }
        });
    }

    /** Nothing configured, so no cap is enforced. */
    public static HorseCapConfig unconfigured() {
        return new HorseCapConfig(OptionalInt.empty());
    }

    /** The policy, or empty when the cap is missing. */
    public Optional<HorseCapPolicy> policy() {
        return maxHorses.isEmpty()
                ? Optional.empty()
                : Optional.of(new HorseCapPolicy(maxHorses.getAsInt()));
    }

    /** True when a cap is present. */
    public boolean complete() {
        return maxHorses.isPresent();
    }

    /** Parses the config file body. */
    public static HorseCapConfig parse(String json) {
        JsonObject object = JsonParser.parseString(json).getAsJsonObject();
        JsonElement element = object.get("maxHorses");
        if (element == null || element.isJsonNull()) {
            return unconfigured();
        }
        return new HorseCapConfig(OptionalInt.of(element.getAsInt()));
    }
}
