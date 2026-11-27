package com.dave.nusacore.core.shop;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;

/**
 * The shop a server owner has to configure: which items it buys, and the four bulk parameters.
 *
 * <p>Every value is required together. A shop that has prices but no threshold would have to invent one, and inventing
 * a price is the one thing the decision log forbids (GQ-074). A half-configured shop therefore buys nothing and says
 * which key is missing, rather than quietly paying something nobody agreed to.
 */
public record ShopConfig(
        Optional<BulkPricing> pricing,
        Optional<ShopCatalog> catalog) {

    /** The keys this record reads, in the order a setup message names them. */
    public static final String[] REQUIRED_KEYS = {
            "bulkThreshold",
            "bulkDropPercentPerUnit",
            "bulkFloorPercent",
            "bulkRecoveryPercentPerHour",
            "prices"
    };

    public ShopConfig {
        Objects.requireNonNull(pricing, "pricing");
        Objects.requireNonNull(catalog, "catalog");
    }

    /** Nothing configured: the shop buys nothing. */
    public static ShopConfig unconfigured() {
        return new ShopConfig(Optional.empty(), Optional.empty());
    }

    /** Both halves, or empty when either is missing. */
    public Optional<Configured> configured() {
        if (pricing.isEmpty() || catalog.isEmpty()) return Optional.empty();
        return Optional.of(new Configured(catalog.get(), pricing.get()));
    }

    public boolean complete() {
        return configured().isPresent();
    }

    /** The first required key that is missing, for a setup message that names the actual gap. */
    public String firstMissingKey() {
        if (pricing.isEmpty()) return "bulkThreshold";
        if (catalog.isEmpty() || catalog.get().size() == 0) return "prices";
        return "";
    }

    /** Parses the config file body. Throws when a present value is out of range. */
    public static ShopConfig parse(String json) {
        JsonObject object = JsonParser.parseString(json).getAsJsonObject();
        OptionalInt threshold = optionalInt(object, "bulkThreshold");
        OptionalInt drop = optionalInt(object, "bulkDropPercentPerUnit");
        OptionalInt floor = optionalInt(object, "bulkFloorPercent");
        OptionalInt recovery = optionalInt(object, "bulkRecoveryPercentPerHour");

        Optional<BulkPricing> pricing = Optional.empty();
        if (threshold.isPresent() && drop.isPresent() && floor.isPresent() && recovery.isPresent()) {
            pricing = Optional.of(new BulkPricing(threshold.getAsInt(), drop.getAsInt(), floor.getAsInt(),
                    recovery.getAsInt()));
        }

        Optional<ShopCatalog> catalog = Optional.empty();
        JsonElement prices = object.get("prices");
        long defaultPrice = 0L;
        JsonElement defaultElement = object.get("defaultPrice");
        if (defaultElement != null && !defaultElement.isJsonNull()) {
            defaultPrice = defaultElement.getAsLong();
        }
        if (prices != null && prices.isJsonObject()) {
            Map<String, Long> parsed = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> entry : prices.getAsJsonObject().entrySet()) {
                if (entry.getValue() == null || entry.getValue().isJsonNull()) continue;
                parsed.put(entry.getKey(), entry.getValue().getAsLong());
            }
            // A default price alone is a working shop: every item sells for it, and the list only refines it.
            if (!parsed.isEmpty() || defaultPrice > 0) {
                catalog = Optional.of(new ShopCatalog(parsed, defaultPrice));
            }
        } else if (defaultPrice > 0) {
            catalog = Optional.of(new ShopCatalog(Map.of(), defaultPrice));
        }
        return new ShopConfig(pricing, catalog);
    }

    /** A sample body, with every value present so it can be copied and edited. */
    public String toJson() {
        JsonObject object = new JsonObject();
        pricing.ifPresent(value -> {
            object.addProperty("bulkThreshold", value.threshold());
            object.addProperty("bulkDropPercentPerUnit", value.dropPercentPerUnit());
            object.addProperty("bulkFloorPercent", value.floorPercent());
            object.addProperty("bulkRecoveryPercentPerHour", value.recoveryPercentPerHour());
        });
        catalog.ifPresent(value -> {
            JsonObject prices = new JsonObject();
            value.prices().forEach(prices::addProperty);
            object.add("prices", prices);
            object.addProperty("defaultPrice", value.defaultPrice());
        });
        return object.toString();
    }

    private static OptionalInt optionalInt(JsonObject object, String name) {
        JsonElement element = object.get(name);
        if (element == null || element.isJsonNull()) return OptionalInt.empty();
        return OptionalInt.of(element.getAsInt());
    }

    /** The two halves together, which is what a working shop is. */
    public record Configured(ShopCatalog catalog, BulkPricing pricing) {
        public Configured {
            Objects.requireNonNull(catalog, "catalog");
            Objects.requireNonNull(pricing, "pricing");
        }
    }
}
