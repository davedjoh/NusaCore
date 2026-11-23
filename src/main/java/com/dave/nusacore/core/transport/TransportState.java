package com.dave.nusacore.core.transport;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * An immutable snapshot of every registered animal.
 *
 * <p>The service replaces this wholesale after a durable write, the same way the claim, guild, quest, and tax caches do,
 * so a reader on the game thread always sees a complete state. Protection reads it on every damage and interaction
 * event, which is why it must never touch storage.
 */
public final class TransportState {
    private final Map<UUID, TransportRegistration> byEntity;

    private TransportState(Map<UUID, TransportRegistration> byEntity) {
        this.byEntity = Map.copyOf(byEntity);
    }

    /** Nothing registered. */
    public static TransportState empty() {
        return new TransportState(Map.of());
    }

    /** A state built from persisted rows. */
    public static TransportState of(Collection<TransportRegistration> registrations) {
        Map<UUID, TransportRegistration> byEntity = new HashMap<>();
        for (TransportRegistration registration : registrations) {
            byEntity.put(registration.entityId(), registration);
        }
        return new TransportState(byEntity);
    }

    /** One registration by entity id. */
    public Optional<TransportRegistration> of(UUID entityId) {
        return Optional.ofNullable(byEntity.get(Objects.requireNonNull(entityId, "entityId")));
    }

    /** True when this entity is registered to anybody. */
    public boolean registered(UUID entityId) {
        return entityId != null && byEntity.containsKey(entityId);
    }

    /**
     * True when {@code player} is not the owner of a registered entity.
     *
     * <p>The protection question in one call: an unregistered entity is nobody's, so it answers false and vanilla
     * behaviour applies.
     */
    public boolean belongsToSomeoneElse(UUID entityId, UUID player) {
        TransportRegistration registration = entityId == null ? null : byEntity.get(entityId);
        return registration != null && !registration.ownedBy(player);
    }

    /** Every registration of one owner, oldest first. */
    public List<TransportRegistration> ofOwner(UUID owner) {
        Objects.requireNonNull(owner, "owner");
        return byEntity.values().stream()
                .filter(registration -> registration.ownedBy(owner))
                .sorted((first, second) -> {
                    int byTime = first.registeredAt().compareTo(second.registeredAt());
                    return byTime != 0 ? byTime : first.entityId().compareTo(second.entityId());
                })
                .toList();
    }

    /** How many animals one owner has registered. */
    public int countOfOwner(UUID owner) {
        Objects.requireNonNull(owner, "owner");
        int count = 0;
        for (TransportRegistration registration : byEntity.values()) {
            if (registration.ownedBy(owner)) {
                count++;
            }
        }
        return count;
    }

    /** Every registration, for diagnostics. */
    public List<TransportRegistration> all() {
        return List.copyOf(byEntity.values());
    }

    /** This state with one registration added or replaced. */
    public TransportState with(TransportRegistration registration) {
        Map<UUID, TransportRegistration> next = new HashMap<>(byEntity);
        next.put(registration.entityId(), registration);
        return new TransportState(next);
    }

    /** This state without one registration. Removing an absent id changes nothing. */
    public TransportState without(UUID entityId) {
        Objects.requireNonNull(entityId, "entityId");
        if (!byEntity.containsKey(entityId)) {
            return this;
        }
        Map<UUID, TransportRegistration> next = new HashMap<>(byEntity);
        next.remove(entityId);
        return new TransportState(next);
    }
}
