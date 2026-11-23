package com.dave.nusacore.server.horse;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

/**
 * Reads the horse mod's own view of who owns what.
 *
 * <p>Two calls are needed, both public in that mod and both reached by reflection because it is only suggested, not
 * required:
 * <ul>
 *   <li>{@code HorseManagement.buildRoster(ServerPlayer)} — one entry per horse a player owns, including a horse that is
 *       dead and waiting to be revived, and including a foal. This is the same list the roster screen shows, so the cap
 *       can never disagree with what the game displays.</li>
 *   <li>{@code IHorseData.bh_getOwner()} — the owner of one horse entity, which is how a breeding is judged when the
 *       person feeding the animals is not the person who owns them.</li>
 * </ul>
 *
 * <p>Every method answers empty rather than guessing when the mod is absent or has changed shape. The caller treats
 * empty as "not countable" and skips the cap, which is the fail-open direction: a missing mod must never stop a player
 * from taming a horse.
 */
public final class IcysHorses {
    private static final String MANAGEMENT = "icy.betterhorses.net.HorseManagement";
    private static final String HORSE_DATA = "icy.betterhorses.net.IHorseData";

    private static final Logger LOGGER = LoggerFactory.getLogger("nusacore");

    /** Resolved once; a failed resolution is remembered so the lookup cost is paid once per session. */
    private static volatile Method buildRoster;

    private static volatile Method ownerGetter;

    private static volatile boolean reported;

    private IcysHorses() {
    }

    /**
     * True when both calls the cap needs can be resolved, so a taming or breeding can actually be judged.
     *
     * <p>Asked once at startup so the log states whether the cap will work, rather than leaving a server owner to
     * discover it by taming a third horse. It resolves the methods and calls nothing, so it is safe before any player
     * exists.
     */
    public static boolean canCount() {
        return resolveRoster() != null && resolveOwnerGetter() != null;
    }

    /**
     * How many horses one player owns, or empty when the horse mod cannot answer.
     *
     * <p>Empty is not zero: a caller that treats an unreadable roster as an empty one would silently let a capped
     * player tame a horse, which is the same outcome but without the log line that says why.
     */
    public static OptionalInt owned(ServerPlayer player) {
        if (player == null) {
            return OptionalInt.empty();
        }
        Method method = buildRoster;
        if (method == null) {
            method = resolveRoster();
            if (method == null) {
                return OptionalInt.empty();
            }
            buildRoster = method;
        }
        try {
            Object roster = method.invoke(null, player);
            if (roster instanceof List<?> entries) {
                return OptionalInt.of(entries.size());
            }
            reportOnce("buildRoster returned " + (roster == null ? "null" : roster.getClass().getName()), null);
            return OptionalInt.empty();
        } catch (ReflectiveOperationException | RuntimeException failure) {
            reportOnce("buildRoster threw", failure);
            return OptionalInt.empty();
        }
    }

    /** The owner of one horse entity, or empty when it has none or the horse mod cannot answer. */
    public static Optional<UUID> ownerOf(Entity horse) {
        if (horse == null) {
            return Optional.empty();
        }
        Method getter = ownerGetter;
        if (getter == null) {
            getter = resolveOwnerGetter();
            if (getter == null) {
                return Optional.empty();
            }
            ownerGetter = getter;
        }
        try {
            Object owner = getter.invoke(horse);
            return owner instanceof UUID uuid ? Optional.of(uuid) : Optional.empty();
        } catch (ReflectiveOperationException | RuntimeException failure) {
            reportOnce("bh_getOwner threw", failure);
            return Optional.empty();
        }
    }

    private static Method resolveRoster() {
        try {
            // initialize = false: a startup probe must not run the third-party mod's static initialisers.
            Class<?> management = Class.forName(MANAGEMENT, false, IcysHorses.class.getClassLoader());
            Method method = management.getMethod("buildRoster", ServerPlayer.class);
            method.setAccessible(true);
            return method;
        } catch (ClassNotFoundException absent) {
            reportOnce("is not installed", null);
            return null;
        } catch (NoSuchMethodException | RuntimeException changed) {
            reportOnce("has no buildRoster(ServerPlayer)", changed);
            return null;
        }
    }

    private static Method resolveOwnerGetter() {
        try {
            Class<?> horseData = Class.forName(HORSE_DATA, false, IcysHorses.class.getClassLoader());
            Method method = horseData.getMethod("bh_getOwner");
            method.setAccessible(true);
            return method;
        } catch (ClassNotFoundException absent) {
            reportOnce("is not installed", null);
            return null;
        } catch (NoSuchMethodException | RuntimeException changed) {
            reportOnce("has no bh_getOwner()", changed);
            return null;
        }
    }

    /** One line per session, so a changed third-party mod cannot fill the log. */
    private static void reportOnce(String problem, Throwable failure) {
        if (reported) {
            return;
        }
        reported = true;
        LOGGER.warn("The horse cap cannot read the horse mod: {} {}; the cap is not enforced this session.",
                MANAGEMENT, problem, failure);
    }
}
