package com.dave.nusacore.server.horse;

import com.dave.nusacore.core.horse.HorseCapPolicy;
import com.dave.nusacore.core.horse.HorseCapRules;
import com.dave.nusacore.core.message.MessageText;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.permission.PermissionNodes;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.OptionalInt;

/**
 * The per-player horse cap.
 *
 * <p>This class is the only place that knows how many horses a player may own. It holds no reference to the mod that
 * owns horses: the mixins ask {@link #decide} before a taming or a breeding proceeds, and {@link IcysHorses} supplies
 * the count, so this stays testable without the third-party mod present.
 *
 * <p>Fail-open on purpose, the opposite of claim protection. When no cap is configured, the roster cannot be read, or
 * the player is exempt, the action passes through untouched. A missing config or a changed mod must never stop someone
 * from taming a horse; the worst case is a cap that is not enforced, which the startup log states.
 */
public final class HorseCap {
    private static final Logger LOGGER = LoggerFactory.getLogger("nusacore");

    private static volatile HorseCapPolicy policy = HorseCapPolicy.none();
    private static volatile boolean enabled;

    private HorseCap() {
    }

    /**
     * Publishes the cap for this server session.
     *
     * <p>When a cap is configured, this also states whether the horse mod's roster can be read, so a server owner
     * learns before anyone tames a horse that the cap will actually be enforced. Without that line a changed method
     * name in the horse mod would only show up as a third horse nobody refused.
     */
    public static void install(HorseCapPolicy next) {
        policy = next == null ? HorseCapPolicy.none() : next;
        enabled = true;
        if (!policy.capped()) {
            return;
        }
        if (IcysHorses.canCount()) {
            LOGGER.info("Horse cap will count horses from the horse mod's roster.");
        } else {
            LOGGER.warn("Horse cap is configured at {} but the horse mod's roster cannot be read, so no horse is"
                    + " refused. Check that icys-better-horses is installed and unchanged.", policy.maxHorses());
        }
    }

    /** Drops the cap, for a stop. */
    public static void clear() {
        policy = HorseCapPolicy.none();
        enabled = false;
    }

    /** True when a cap is in force. */
    public static boolean enforced() {
        return enabled && policy.capped();
    }

    /** The cap currently in force, or 0 when none is. */
    public static int cap() {
        return policy.maxHorses();
    }

    /**
     * The decision for one player taking on one more horse.
     *
     * <p>{@link HorseCapRules.Decision#UNCAPPED} is answered both when no cap is configured and when the roster cannot
     * be read, because in either case there is no count worth judging.
     */
    public static HorseCapRules.Decision decide(ServerPlayer player) {
        if (!enforced() || player == null) {
            return HorseCapRules.Decision.UNCAPPED;
        }
        if (PermissionNodes.check(player, PermissionNodes.HORSE_CAP_EXEMPT)) {
            return HorseCapRules.Decision.UNCAPPED;
        }
        OptionalInt owned = IcysHorses.owned(player);
        if (owned.isEmpty()) {
            return HorseCapRules.Decision.UNCAPPED;
        }
        return HorseCapRules.decide(policy, owned.getAsInt());
    }

    /** The message to send when the player already holds the maximum. */
    public static Component refusalMessage() {
        return MessageText.component(Messages.HORSE_CAP_FULL, policy.maxHorses());
    }
}
