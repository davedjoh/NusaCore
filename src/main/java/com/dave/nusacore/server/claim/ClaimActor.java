package com.dave.nusacore.server.claim;

import com.dave.nusacore.core.claim.ClaimKey;

import java.util.Objects;
import java.util.UUID;

/**
 * The player and chunk a claim command acts on, captured when the command executes.
 *
 * <p>Trust may resolve a name asynchronously. Capturing the chunk here means a lookup that finishes after the
 * player walked into another chunk still changes the claim the player was standing in when they ran the command.
 *
 * @param player the executing player's UUID
 * @param key the claim key of the chunk the player occupied at execution time
 */
public record ClaimActor(UUID player, ClaimKey key) {
    public ClaimActor {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(key, "key");
    }
}
