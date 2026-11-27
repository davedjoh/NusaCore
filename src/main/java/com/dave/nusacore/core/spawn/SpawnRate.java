package com.dave.nusacore.core.spawn;

import java.util.Map;

/**
 * The spawn rate in force for this server session.
 *
 * <p>A holder rather than a field on the mixins, for the same reason {@code ProtectionRuntime} exists: a mixin is a
 * singleton for the whole JVM and a config belongs to one server run. The instance is replaced on every start and
 * dropped on stop, so a restarted server never inherits the previous run's numbers.
 *
 * <p>Before any server starts the answer is {@link SpawnRateConfig#vanilla()}, which lets every attempt through. A
 * client, a test, or a mixin that runs before the lifecycle event therefore sees the untouched game.
 */
public final class SpawnRate {

    private static volatile SpawnRateConfig current = SpawnRateConfig.vanilla();

    private SpawnRate() {
    }

    /** Publishes the config for this session. {@code null} means vanilla. */
    public static void install(SpawnRateConfig config) {
        current = config == null ? SpawnRateConfig.vanilla() : config;
    }

    /** Drops the config back to vanilla, for a stop. */
    public static void clear() {
        current = SpawnRateConfig.vanilla();
    }

    /** The config for this session, never {@code null}. */
    public static SpawnRateConfig config() {
        return current;
    }

    /** True when a spawn attempt in this category should be refused outright. */
    public static boolean refused(String category, double roll) {
        SpawnRateConfig config = current;
        if (config.inert()) {
            return false;
        }
        return roll >= config.chanceFor(category);
    }

    /** The per-chunk cap for this category, or the vanilla value when nothing overrides it. */
    public static int capFor(String category, int vanilla) {
        return current.capFor(category, vanilla);
    }

    /** A one-line description of the active settings, for the startup log. */
    public static String describe() {
        SpawnRateConfig config = current;
        if (config.inert()) {
            return "vanilla";
        }
        return "global chance " + config.globalChance()
                + ", per-category chance " + Map.copyOf(config.categoryChance())
                + ", per-chunk caps " + Map.copyOf(config.maxPerChunk());
    }
}
