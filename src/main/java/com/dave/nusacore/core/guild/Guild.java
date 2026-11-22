package com.dave.nusacore.core.guild;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * One guild: its identity, its visible text, its members, and the purchase that created it.
 *
 * <p>{@code purchasePrice} is the price that was actually charged, not the configured price of the day (GQ-025). A
 * disband refund is computed from it, so a later price change cannot inflate a refund.
 *
 * <p>{@code purchaseOperationId} is the currency operation that paid for the guild. Keeping it on the row means a
 * purchase can be traced from the guild back to one ledger entry, which is what "atomic and auditable" (GQ-026)
 * requires of a paid creation.
 *
 * <p>There is exactly one {@link GuildRole#OWNER} member and the record refuses to exist otherwise, so an ownerless
 * guild cannot be constructed by a bug or read from a half-written row.
 */
public record Guild(
        UUID id,
        String name,
        String nameKey,
        String description,
        Map<UUID, GuildRole> members,
        long purchasePrice,
        UUID purchaseOperationId,
        Instant createdAt) {

    public Guild {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(nameKey, "nameKey");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(members, "members");
        Objects.requireNonNull(purchaseOperationId, "purchaseOperationId");
        Objects.requireNonNull(createdAt, "createdAt");
        if (purchasePrice < 0) {
            throw new IllegalArgumentException("purchase price cannot be negative");
        }
        if (!nameKey.equals(GuildNames.key(name))) {
            throw new IllegalArgumentException("nameKey must be the case-insensitive form of the name");
        }
        members = Map.copyOf(members);
        long owners = members.values().stream().filter(role -> role == GuildRole.OWNER).count();
        if (owners != 1) {
            throw new IllegalArgumentException("a guild has exactly one owner, got " + owners);
        }
    }

    /** The owner's player id, derived from the member map so it can never disagree with it. */
    public UUID ownerId() {
        for (Map.Entry<UUID, GuildRole> entry : members.entrySet()) {
            if (entry.getValue() == GuildRole.OWNER) {
                return entry.getKey();
            }
        }
        throw new IllegalStateException("guild " + id + " has no owner");
    }

    /** How many players belong, owner included. */
    public int memberCount() {
        return members.size();
    }

    /** The role of one player, or empty when they do not belong. */
    public Optional<GuildRole> roleOf(UUID player) {
        return Optional.ofNullable(members.get(player));
    }

    /** True when the player is the owner. */
    public boolean isOwner(UUID player) {
        return members.get(player) == GuildRole.OWNER;
    }

    /** True when the player belongs in any role. */
    public boolean isMember(UUID player) {
        return members.containsKey(player);
    }

    /** This guild with one more member. */
    public Guild withMember(UUID player, GuildRole role) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(role, "role");
        if (role == GuildRole.OWNER) {
            throw new IllegalArgumentException("a guild has one owner; transfer ownership instead");
        }
        Map<UUID, GuildRole> next = new LinkedHashMap<>(members);
        next.put(player, role);
        return new Guild(id, name, nameKey, description, next, purchasePrice, purchaseOperationId, createdAt);
    }

    /** This guild without one member. Removing a player who does not belong changes nothing. */
    public Guild withoutMember(UUID player) {
        Objects.requireNonNull(player, "player");
        if (!members.containsKey(player)) {
            return this;
        }
        Map<UUID, GuildRole> next = new LinkedHashMap<>(members);
        next.remove(player);
        return new Guild(id, name, nameKey, description, next, purchasePrice, purchaseOperationId, createdAt);
    }

    /** This guild with a new owner; the previous owner becomes a member (GQ-022). */
    public Guild withOwner(UUID newOwner) {
        Objects.requireNonNull(newOwner, "newOwner");
        if (!members.containsKey(newOwner)) {
            throw new IllegalArgumentException("ownership can only move to a member");
        }
        UUID previous = ownerId();
        Map<UUID, GuildRole> next = new LinkedHashMap<>(members);
        next.put(previous, GuildRole.MEMBER);
        next.put(newOwner, GuildRole.OWNER);
        return new Guild(id, name, nameKey, description, next, purchasePrice, purchaseOperationId, createdAt);
    }

    /** This guild with a different name. */
    public Guild withName(String newName) {
        return new Guild(id, newName, GuildNames.key(newName), description, members, purchasePrice,
                purchaseOperationId, createdAt);
    }

    /** This guild with a different description. */
    public Guild withDescription(String newDescription) {
        return new Guild(id, name, nameKey, newDescription, members, purchasePrice, purchaseOperationId, createdAt);
    }

    /** The member map in a stable order, owner first. */
    public Map<UUID, GuildRole> membersInDisplayOrder() {
        Map<UUID, GuildRole> ordered = new LinkedHashMap<>();
        UUID owner = ownerId();
        ordered.put(owner, GuildRole.OWNER);
        members.entrySet().stream()
                .filter(entry -> !entry.getKey().equals(owner))
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> ordered.put(entry.getKey(), entry.getValue()));
        return Collections.unmodifiableMap(ordered);
    }
}
