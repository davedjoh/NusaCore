package com.dave.nusacore.core.transport;

import java.util.Objects;

/**
 * The outcome of one transport request.
 *
 * <p>A refusal is a decision, not an exception. {@link #amount()} carries the figure the answer needs: the price that
 * was charged, or the cap that was reached.
 */
public record TransportResult(Status status, TransportRegistration registration, long amount, String detail) {

    public TransportResult {
        Objects.requireNonNull(status, "status");
    }

    /** A refusal with no registration and no figure. */
    public static TransportResult of(Status status) {
        return new TransportResult(status, null, 0L, null);
    }

    /** A refusal that names one piece of text, such as a missing setting. */
    public static TransportResult of(Status status, String detail) {
        return new TransportResult(status, null, 0L, detail);
    }

    /** A refusal that names a figure, such as the cap. */
    public static TransportResult of(Status status, long amount) {
        return new TransportResult(status, null, amount, null);
    }

    /** A decision that names the registration. */
    public static TransportResult registration(Status status, TransportRegistration registration, long amount) {
        return new TransportResult(status, Objects.requireNonNull(registration, "registration"), amount, null);
    }

    /** True when something durable changed. */
    public boolean changed() {
        return status.changed();
    }

    /** Every decision a transport request can reach. */
    public enum Status {
        // --- accepted, with a change ---
        REGISTERED(true),
        RELEASED(true),

        // --- refused, nothing changed ---
        NOT_READY(false),
        STORAGE_ERROR(false),
        /** The licence price is not configured. */
        NOT_CONFIGURED(false),
        /** This animal already has an owner. */
        ALREADY_REGISTERED(false),
        /** The animal is not registered, so there is nothing to release. */
        UNKNOWN_TRANSPORT(false),
        /** The animal belongs to another player. */
        NOT_OWNER(false),
        /** The wallet cannot cover the licence price. */
        INSUFFICIENT_FUNDS(false),
        /** This player already holds the configured number of licences. */
        LIMIT_REACHED(false),
        /** A retried request whose operation already appears in the ledger. */
        ALREADY_APPLIED(false);

        private final boolean changed;

        Status(boolean changed) {
            this.changed = changed;
        }

        /** True when this status means a durable change happened. */
        public boolean changed() {
            return changed;
        }
    }
}
