package com.dave.nusacore.core.identity;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * One player's stable identity, as the server knows it.
 *
 * <p>{@code displayName} is the name the player was last seen under, and {@code names} is every name this identity has
 * used. The list matters because of how the server authenticates today: with {@code online-mode=false} a UUID is
 * derived from the current username, so a rename arrives as a <em>different</em> UUID. Recording names is what lets an
 * administrator see that two UUIDs are the same person instead of guessing from a typo.
 *
 * @param nusaid the printed id, canonical form
 * @param displayName the most recent name, for chat and the menu
 * @param firstSeen when this identity was created
 * @param lastSeen the last time any linked UUID connected
 * @param revokedAt when an administrator detached this identity from using it, or {@code null} while it is active
 * @param names every name recorded for this identity, most recent first
 * @param links every UUID that has been attached to this identity
 */
public record PlayerIdentity(
        String nusaid,
        String displayName,
        Instant firstSeen,
        Instant lastSeen,
        Instant revokedAt,
        List<String> names,
        List<Link> links) {

    public PlayerIdentity {
        Objects.requireNonNull(nusaid, "nusaid");
        Objects.requireNonNull(displayName, "displayName");
        Objects.requireNonNull(firstSeen, "firstSeen");
        Objects.requireNonNull(lastSeen, "lastSeen");
        names = names == null ? List.of() : List.copyOf(names);
        links = links == null ? List.of() : List.copyOf(links);
        if (!NusaIds.isValid(nusaid)) throw new IllegalArgumentException("Not a NusaID: " + nusaid);
        if (displayName.isBlank()) throw new IllegalArgumentException("displayName must not be blank");
    }

    /** A UUID that has been attached to this identity. Never deleted: it is the history a rename leaves behind. */
    public record Link(UUID playerUuid, Instant linkedAt, Instant lastSeen) {
        public Link {
            Objects.requireNonNull(playerUuid, "playerUuid");
            Objects.requireNonNull(linkedAt, "linkedAt");
            Objects.requireNonNull(lastSeen, "lastSeen");
        }
    }

    /** True while the identity may still be used. A revoked id keeps its history but stops resolving. */
    public boolean active() {
        return revokedAt == null;
    }
}
