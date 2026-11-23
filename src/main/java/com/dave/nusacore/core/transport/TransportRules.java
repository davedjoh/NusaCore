package com.dave.nusacore.core.transport;

import java.util.Objects;
import java.util.UUID;

/**
 * The transport rules as pure functions.
 *
 * <p>Nothing here reads a database or a game object. The repository calls these from inside its transaction, so the same
 * function a unit test exercises is the one that decides a live purchase.
 */
public final class TransportRules {

    private TransportRules() {
    }

    /** A decision: allowed, or the refusal to report. */
    public record Decision(TransportResult.Status status, boolean allowed) {
        public Decision {
            Objects.requireNonNull(status, "status");
        }

        static Decision allow(TransportResult.Status status) {
            return new Decision(status, true);
        }

        static Decision refuse(TransportResult.Status status) {
            return new Decision(status, false);
        }
    }

    /**
     * Whether one animal may be registered.
     *
     * <p>The order matters for the message a player sees: an unconfigured server is told so before being told the
     * animal already has an owner, because the first is the thing the administrator has to fix.
     */
    public static Decision decideRegister(TransportState state, UUID actor, UUID entityId, TransportPolicy policy) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(entityId, "entityId");
        Objects.requireNonNull(policy, "policy");
        if (policy.unconfigured()) {
            return Decision.refuse(TransportResult.Status.NOT_CONFIGURED);
        }
        if (state.registered(entityId)) {
            return Decision.refuse(TransportResult.Status.ALREADY_REGISTERED);
        }
        if (!policy.withinCap(state.countOfOwner(actor))) {
            return Decision.refuse(TransportResult.Status.LIMIT_REACHED);
        }
        return Decision.allow(TransportResult.Status.REGISTERED);
    }

    /**
     * Whether a registration may be released by this actor.
     *
     * <p>Only the owner may release. An animal nobody registered is refused rather than silently ignored, because a
     * player who typed the command expects to know whether it did anything.
     */
    public static Decision decideRelease(TransportState state, UUID actor, UUID entityId) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(entityId, "entityId");
        TransportRegistration registration = state.of(entityId).orElse(null);
        if (registration == null) {
            return Decision.refuse(TransportResult.Status.UNKNOWN_TRANSPORT);
        }
        if (!registration.ownedBy(actor)) {
            return Decision.refuse(TransportResult.Status.NOT_OWNER);
        }
        return Decision.allow(TransportResult.Status.RELEASED);
    }

    /**
     * Whether {@code player} is barred from an entity because someone else owns it.
     *
     * <p>The protection rule in one call. An unregistered entity is nobody's, so vanilla behaviour applies; a registered
     * entity belongs to its owner alone, wherever it stands.
     */
    public static boolean ownedByAnother(TransportState state, UUID entityId, UUID player) {
        Objects.requireNonNull(state, "state");
        return state.belongsToSomeoneElse(entityId, player);
    }
}
