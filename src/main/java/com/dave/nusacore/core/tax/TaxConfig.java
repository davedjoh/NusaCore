package com.dave.nusacore.core.tax;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;

/**
 * The tax tariffs a server owner has to supply.
 *
 * <p>Every number here is an open product parameter. The decision log settles the <em>shape</em> of asset tax (a ring,
 * GQ-065 and GQ-068) and that clan tax is a recurring owner-only charge (GQ-063, GQ-069), but not one price. An open
 * parameter must not be filled in silently, so this record has no default: a missing value keeps the whole policy
 * unconfigured and no invoice is ever issued.
 *
 * <p>All five values are required together, not independently. A server that sets the core price but not the belt
 * price would otherwise issue invoices for one ring and nothing for the rest, and the gap would be invisible until a
 * player complained. Refusing the whole policy makes the misconfiguration loud at startup instead.
 *
 * <p>Fields:
 * <ul>
 *   <li>{@code assetTaxCorePrice} - the price inside 100 m of the lobby.</li>
 *   <li>{@code assetTaxBeltPrice} - the price across the cheap belt, from 1 km to the frontier.</li>
 *   <li>{@code assetTaxFrontierPrice} - the capped price beyond the frontier.</li>
 *   <li>{@code assetTaxFrontierKm} - where the belt ends, 2 or 3.</li>
 *   <li>{@code clanTaxPrice} - the flat amount a clan owner owes each cycle.</li>
 * </ul>
 */
public record TaxConfig(
        OptionalLong assetTaxCorePrice,
        OptionalLong assetTaxBeltPrice,
        OptionalLong assetTaxFrontierPrice,
        OptionalInt assetTaxFrontierKm,
        OptionalLong clanTaxPrice) {

    /** The keys this record reads, in the order a setup message names them. */
    public static final String[] REQUIRED_KEYS = {
            "assetTaxCorePrice",
            "assetTaxBeltPrice",
            "assetTaxFrontierPrice",
            "assetTaxFrontierKm",
            "clanTaxPrice"
    };

    public TaxConfig {
        Objects.requireNonNull(assetTaxCorePrice, "assetTaxCorePrice");
        Objects.requireNonNull(assetTaxBeltPrice, "assetTaxBeltPrice");
        Objects.requireNonNull(assetTaxFrontierPrice, "assetTaxFrontierPrice");
        Objects.requireNonNull(assetTaxFrontierKm, "assetTaxFrontierKm");
        Objects.requireNonNull(clanTaxPrice, "clanTaxPrice");
        assetTaxCorePrice.ifPresent(price -> requirePrice(price, "assetTaxCorePrice"));
        assetTaxBeltPrice.ifPresent(price -> requirePrice(price, "assetTaxBeltPrice"));
        assetTaxFrontierPrice.ifPresent(price -> requirePrice(price, "assetTaxFrontierPrice"));
        clanTaxPrice.ifPresent(price -> requirePrice(price, "clanTaxPrice"));
        assetTaxFrontierKm.ifPresent(value -> {
            if (!TaxPolicy.validFrontierKm(value)) {
                throw new IllegalArgumentException("assetTaxFrontierKm must be 2 or 3, got " + value);
            }
        });
    }

    /** Nothing configured. */
    public static TaxConfig unconfigured() {
        return new TaxConfig(OptionalLong.empty(), OptionalLong.empty(), OptionalLong.empty(),
                OptionalInt.empty(), OptionalLong.empty());
    }

    /** The policy, or empty when any required value is missing. */
    public Optional<TaxPolicy> policy() {
        if (assetTaxCorePrice.isEmpty() || assetTaxBeltPrice.isEmpty() || assetTaxFrontierPrice.isEmpty()
                || assetTaxFrontierKm.isEmpty() || clanTaxPrice.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new TaxPolicy(
                assetTaxCorePrice.getAsLong(),
                assetTaxBeltPrice.getAsLong(),
                assetTaxFrontierPrice.getAsLong(),
                assetTaxFrontierKm.getAsInt(),
                clanTaxPrice.getAsLong()));
    }

    /** True when every required value is present. */
    public boolean complete() {
        return policy().isPresent();
    }

    /** The first required key that is missing, for a setup message that names the actual gap. */
    public String firstMissingKey() {
        if (assetTaxCorePrice.isEmpty()) return "assetTaxCorePrice";
        if (assetTaxBeltPrice.isEmpty()) return "assetTaxBeltPrice";
        if (assetTaxFrontierPrice.isEmpty()) return "assetTaxFrontierPrice";
        if (assetTaxFrontierKm.isEmpty()) return "assetTaxFrontierKm";
        if (clanTaxPrice.isEmpty()) return "clanTaxPrice";
        return "";
    }

    /** Parses the config file body. */
    public static TaxConfig parse(String json) {
        JsonObject object = JsonParser.parseString(json).getAsJsonObject();
        return new TaxConfig(
                optionalLong(object, "assetTaxCorePrice"),
                optionalLong(object, "assetTaxBeltPrice"),
                optionalLong(object, "assetTaxFrontierPrice"),
                optionalInt(object, "assetTaxFrontierKm"),
                optionalLong(object, "clanTaxPrice"));
    }

    /** A sample body for documentation, with every value present so it can be copied and edited. */
    public String toJson() {
        JsonObject object = new JsonObject();
        assetTaxCorePrice.ifPresent(value -> object.addProperty("assetTaxCorePrice", value));
        assetTaxBeltPrice.ifPresent(value -> object.addProperty("assetTaxBeltPrice", value));
        assetTaxFrontierPrice.ifPresent(value -> object.addProperty("assetTaxFrontierPrice", value));
        assetTaxFrontierKm.ifPresent(value -> object.addProperty("assetTaxFrontierKm", value));
        clanTaxPrice.ifPresent(value -> object.addProperty("clanTaxPrice", value));
        return object.toString();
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

    private static void requirePrice(long price, String name) {
        if (!TaxPolicy.validPrice(price)) {
            throw new IllegalArgumentException(name + " must be between 0 and " + TaxPolicy.MAX_PRICE);
        }
    }
}
