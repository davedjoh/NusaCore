package com.dave.nusacore.core.horse;

/**
 * The per-player horse cap.
 *
 * <p>GQ-073 settles the cap at two horses per player, counting every horse the player owns — including one that is dead
 * and waiting to be revived, and including a foal. The alternative, excluding dead horses, would let a player who lost a
 * horse tame a replacement without ever paying the revival fee, which turns that fee into an option rather than a cost.
 *
 * <p>No value has a default, for the same reason every other price and limit in this mod has none: the decision log
 * settles the shape and not the number. A server that does not configure a cap enforces none, which is the fail-open
 * direction — a missing config must not stop a player from taming a horse.
 *
 * @param maxHorses how many horses one player may own, 0 for no cap
 */
public record HorseCapPolicy(int maxHorses) {

    /** The largest cap accepted. A roster is read by a human. */
    public static final int MAX_CAP = 512;

    public HorseCapPolicy {
        if (maxHorses < 0 || maxHorses > MAX_CAP) {
            throw new IllegalArgumentException("maxHorses must be between 0 and " + MAX_CAP);
        }
    }

    /** True when a cap is configured. */
    public boolean capped() {
        return maxHorses > 0;
    }

    /** True when this player may take on one more horse. */
    public boolean withinCap(int alreadyOwned) {
        return !capped() || alreadyOwned < maxHorses;
    }

    /** A policy that enforces nothing, used before configuration is read. */
    public static HorseCapPolicy none() {
        return new HorseCapPolicy(0);
    }

    /** Guard used by config parsing, kept here so both sides share one bound. */
    public static boolean validCap(int value) {
        return value >= 0 && value <= MAX_CAP;
    }
}
