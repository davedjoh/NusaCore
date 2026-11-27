package com.dave.nusacore.core.claim;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.Optional;

/**
 * The claim price file, as data.
 *
 * <p>Both values are required together. A file that sets a free allowance but no price would let a player claim past
 * the allowance for free, so an incomplete file disables claiming rather than half-applying: the server keeps running
 * and the log names the missing key.
 */
public record ClaimConfig(Optional<ClaimAllowance> allowance) {

    /** Nothing configured, so claiming is refused. */
    public static ClaimConfig unconfigured() {
        return new ClaimConfig(Optional.empty());
    }

    /** True when both values are present. */
    public boolean complete() {
        return allowance.isPresent();
    }

    /** Parses the config file body. */
    public static ClaimConfig parse(String json) {
        JsonObject object = JsonParser.parseString(json).getAsJsonObject();
        JsonElement free = object.get("freeBlocks");
        JsonElement price = object.get("pricePerBlock");
        if (free == null || free.isJsonNull() || price == null || price.isJsonNull()) {
            return unconfigured();
        }
        return new ClaimConfig(Optional.of(new ClaimAllowance(free.getAsLong(), price.getAsLong())));
    }
}
