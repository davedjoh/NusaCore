package com.dave.nusacore.core.spawn;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * How much natural mob spawning this server allows.
 *
 * <p>{@code globalChance} decides whether a spawn attempt survives at all; {@code categoryChance} scales that per
 * {@link net.minecraft.world.entity.MobCategory}; {@code maxPerChunk} replaces the vanilla per-chunk cap. Lowering the
 * cap is what reduces density — a chance alone only delays the first spawn, because a chunk fills up eventually.
 *
 * <p>Every key is optional and absent means vanilla, never zero. A server that deletes the file gets the game it would
 * have had without this mod.
 *
 * @param globalChance   chance [0, 1] that one natural spawn attempt is allowed
 * @param categoryChance extra multiplier [0, 1] per category serialised name
 * @param maxPerChunk    replacement per-chunk cap per category serialised name, at least 1
 */
public record SpawnRateConfig(double globalChance, Map<String, Double> categoryChance,
        Map<String, Integer> maxPerChunk) {

    /** The largest per-chunk cap accepted. Vanilla's highest is 70 monsters per chunk. */
    public static final int MAX_PER_CHUNK_CAP = 512;

    public SpawnRateConfig {
        Objects.requireNonNull(categoryChance, "categoryChance");
        Objects.requireNonNull(maxPerChunk, "maxPerChunk");
        if (!(globalChance >= 0.0 && globalChance <= 1.0)) {
            throw new IllegalArgumentException("globalChance must be between 0 and 1, was " + globalChance);
        }
        categoryChance.forEach((category, chance) -> {
            if (!(chance >= 0.0 && chance <= 1.0)) {
                throw new IllegalArgumentException(
                        "categoryChance for " + category + " must be between 0 and 1, was " + chance);
            }
        });
        maxPerChunk.forEach((category, cap) -> {
            if (cap < 1 || cap > MAX_PER_CHUNK_CAP) {
                throw new IllegalArgumentException(
                        "maxPerChunk for " + category + " must be between 1 and " + MAX_PER_CHUNK_CAP);
            }
        });
        categoryChance = Map.copyOf(categoryChance);
        maxPerChunk = Map.copyOf(maxPerChunk);
    }

    /** Vanilla behaviour: every attempt allowed, no cap touched. */
    public static SpawnRateConfig vanilla() {
        return new SpawnRateConfig(1.0, Map.of(), Map.of());
    }

    /** True when this config changes nothing, so the spawn hooks can be skipped entirely. */
    public boolean inert() {
        return globalChance >= 1.0 && categoryChance.isEmpty() && maxPerChunk.isEmpty();
    }

    /** The surviving chance for one category, already multiplied by the global chance. */
    public double chanceFor(String category) {
        return globalChance * categoryChance.getOrDefault(category, 1.0);
    }

    /** The per-chunk cap for one category, or {@code vanilla} when this category is not overridden. */
    public int capFor(String category, int vanilla) {
        return maxPerChunk.getOrDefault(category, vanilla);
    }

    /** Parses the config file body. Unknown keys are ignored so an older or newer file still loads. */
    public static SpawnRateConfig parse(String json) {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        return new SpawnRateConfig(
                readDouble(root, "globalChance", 1.0),
                readDoubles(root, "categoryChance"),
                readInts(root, "maxPerChunk"));
    }

    private static double readDouble(JsonObject root, String key, double fallback) {
        JsonElement element = root.get(key);
        return element == null || element.isJsonNull() ? fallback : element.getAsDouble();
    }

    private static Map<String, Double> readDoubles(JsonObject root, String key) {
        Map<String, Double> values = new LinkedHashMap<>();
        JsonElement element = root.get(key);
        if (element != null && element.isJsonObject()) {
            element.getAsJsonObject().entrySet()
                    .forEach(entry -> values.put(entry.getKey(), entry.getValue().getAsDouble()));
        }
        return values;
    }

    private static Map<String, Integer> readInts(JsonObject root, String key) {
        Map<String, Integer> values = new LinkedHashMap<>();
        JsonElement element = root.get(key);
        if (element != null && element.isJsonObject()) {
            element.getAsJsonObject().entrySet()
                    .forEach(entry -> values.put(entry.getKey(), entry.getValue().getAsInt()));
        }
        return values;
    }
}
