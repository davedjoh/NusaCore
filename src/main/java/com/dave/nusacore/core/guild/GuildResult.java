package com.dave.nusacore.core.guild;

import java.util.Objects;
import java.util.UUID;

/**
 * The outcome of one guild request.
 *
 * <p>A status is a decision, not an exception: a refusal such as {@link Status#GUILD_FULL} is as normal an answer as
 * {@link Status#CREATED}, and the command layer renders both. {@link #guild()} is the guild the request produced or
 * acted on, and is {@code null} for a refusal that never reached a guild.
 *
 * <p>{@link #amount()} carries the Scrip figure the status needs to be rendered: the price charged, the refund
 * returned, the configured price that could not be paid, or the member cap that was reached. It is 0 when the status
 * has no money or count in it.
 */
public record GuildResult(Status status, Guild guild, long amount, String detail) {

    public GuildResult {
        Objects.requireNonNull(status, "status");
    }

    /** A refusal with no guild and no figure. */
    public static GuildResult of(Status status) {
        return new GuildResult(status, null, 0L, null);
    }

    /** A refusal that needs one piece of text, such as a name or a setting. */
    public static GuildResult of(Status status, String detail) {
        return new GuildResult(status, null, 0L, detail);
    }

    /** A refusal that needs one figure, such as the price or the cap. */
    public static GuildResult of(Status status, long amount) {
        return new GuildResult(status, null, amount, null);
    }

    /** A decision that names a guild. */
    public static GuildResult guild(Status status, Guild guild) {
        return new GuildResult(status, Objects.requireNonNull(guild, "guild"), 0L, null);
    }

    /** A decision that names a guild and a figure. */
    public static GuildResult guild(Status status, Guild guild, long amount) {
        return new GuildResult(status, Objects.requireNonNull(guild, "guild"), amount, null);
    }

    /** True when the request changed something. */
    public boolean changed() {
        return status.changed();
    }

    /** Every decision a guild request can reach. */
    public enum Status {
        // --- accepted, with a change ---
        CREATED(true),
        DISBANDED(true),
        RENAMED(true),
        DESCRIPTION_CHANGED(true),
        INVITED(true),
        JOINED(true),
        DECLINED(true),
        LEFT(true),
        KICKED(true),
        OWNERSHIP_TRANSFERRED(true),

        // --- refused, nothing changed ---
        /** A setting this command needs is not configured on the server. */
        NOT_CONFIGURED(false),
        /** Guild storage has not finished loading. */
        NOT_READY(false),
        /** The durable write failed. */
        STORAGE_ERROR(false),
        NAME_INVALID(false),
        NAME_TAKEN(false),
        /** The requested name is the current one, so nothing was charged. */
        NAME_UNCHANGED(false),
        DESCRIPTION_INVALID(false),
        /** The requested description is the current one, so nothing was charged. */
        DESCRIPTION_UNCHANGED(false),
        /** The actor already belongs to a guild (GQ-018). */
        ALREADY_IN_GUILD(false),
        /** The actor belongs to no guild. */
        NO_GUILD(false),
        /** Only the owner may do this (GQ-012, GQ-021). */
        NOT_OWNER(false),
        /** The guild is at the server's member cap (GQ-024). */
        GUILD_FULL(false),
        /** The actor cannot pay the price. */
        INSUFFICIENT_FUNDS(false),
        INVITE_SELF(false),
        ALREADY_INVITED(false),
        NO_INVITE(false),
        /** The owner cannot leave without transferring ownership or disbanding (GQ-023). */
        OWNER_CANNOT_LEAVE(false),
        CANNOT_KICK_SELF(false),
        /** The target is not a plain member, so the action does not apply. */
        TARGET_NOT_MEMBER(false),
        TRANSFER_SELF(false),
        /** The target already belongs to a guild. */
        TARGET_IN_GUILD(false),
        /** A paid request carried an operation id that is already in the ledger. */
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
