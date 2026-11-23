package com.dave.nusacore.core.transport;

import java.util.Objects;
import java.util.UUID;

/**
 * One transport intent, before any rule has been applied.
 *
 * <p>A request carries only what the caller supplied. Whether the animal is already registered, whether the wallet
 * covers the price, and whether the cap is reached are all decided inside the write transaction against the state that
 * is about to change, so a request can be retried against fresh state.
 */
public sealed interface TransportRequest {

    /**
     * Buy a licence for one animal.
     *
     * @param actor the player paying, which is also the owner
     * @param entityId the animal's UUID
     * @param entityType the namespaced entity type, for display and audit
     * @param operationId the currency operation, which makes the request idempotent
     */
    record Register(UUID actor, UUID entityId, String entityType, UUID operationId) implements TransportRequest {
        public Register {
            Objects.requireNonNull(actor, "actor");
            Objects.requireNonNull(entityId, "entityId");
            Objects.requireNonNull(operationId, "operationId");
        }
    }

    /**
     * Give up a licence.
     *
     * <p>No refund: the price is a sink, the same rule tax follows (GQ-052). Releasing frees the cap slot and removes
     * the protection, so a player who wants to re-home an animal can.
     */
    record Release(UUID actor, UUID entityId) implements TransportRequest {
        public Release {
            Objects.requireNonNull(actor, "actor");
            Objects.requireNonNull(entityId, "entityId");
        }
    }

    /**
     * Drop a licence because the animal died.
     *
     * <p>Its own request rather than a silent delete so the removal goes through the same transaction and the same
     * committed-view replacement as every other change. There is nobody to charge and nothing to refund.
     */
    record ReleaseOnDeath(UUID entityId) implements TransportRequest {
        public ReleaseOnDeath {
            Objects.requireNonNull(entityId, "entityId");
        }
    }
}
