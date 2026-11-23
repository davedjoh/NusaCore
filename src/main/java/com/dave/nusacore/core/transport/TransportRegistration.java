package com.dave.nusacore.core.transport;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One animal that a player has paid to own.
 *
 * <p>GQ-066 fixes transport tax as a fixed amount and leaves the mechanism open; GQ-071 settles it as a one-time
 * licence rather than a recurring invoice. The reason is in that decision: a horse dies or wanders off, and a recurring
 * bill for an animal that no longer exists is a bug factory, not a tax sink.
 *
 * <p>The entity is identified by its Minecraft UUID, which survives a chunk unload and a server restart, so a
 * registered animal stays registered across both. It does <em>not</em> survive death, which is why
 * {@code AFTER_DEATH} releases the row.
 *
 * @param entityId the entity's UUID
 * @param ownerId the player who paid
 * @param entityType the namespaced entity type, kept for display and audit
 * @param registeredAt when the licence was bought
 * @param operationId the currency operation that paid for it, so a licence traces back to one ledger row
 */
public record TransportRegistration(
        UUID entityId,
        UUID ownerId,
        String entityType,
        Instant registeredAt,
        UUID operationId) {

    /** The longest entity type accepted, generous for a modded entity id. */
    public static final int MAX_ENTITY_TYPE = 128;

    public TransportRegistration {
        Objects.requireNonNull(entityId, "entityId");
        Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(registeredAt, "registeredAt");
        Objects.requireNonNull(operationId, "operationId");
        entityType = entityType == null ? "" : entityType.trim();
        if (entityType.isEmpty() || entityType.length() > MAX_ENTITY_TYPE) {
            throw new IllegalArgumentException(
                    "entity type must be 1 to " + MAX_ENTITY_TYPE + " characters");
        }
    }

    /** True when this registration belongs to that player. */
    public boolean ownedBy(UUID player) {
        return ownerId.equals(player);
    }
}
