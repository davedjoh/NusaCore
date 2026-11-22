package com.dave.nusacore.core.guild;

import java.util.Objects;
import java.util.UUID;

/**
 * One guild intent, before any rule has been applied.
 *
 * <p>Requests carry only what the caller supplied. Everything the rules resolve — the normalised name, the configured
 * price, the guild the actor belongs to, the refund — is decided by {@link GuildRules} against a {@link GuildState},
 * so the same request can be replayed against fresh state inside a transaction without the caller having made a
 * decision from a stale snapshot.
 */
public sealed interface GuildRequest {

    /** The player who issued the request. */
    UUID actor();

    /** Create a guild and charge the actor the configured price. */
    record Create(UUID actor, String name, UUID guildId, UUID operationId) implements GuildRequest {
        public Create {
            Objects.requireNonNull(actor, "actor");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(guildId, "guildId");
            Objects.requireNonNull(operationId, "operationId");
        }
    }

    /** Rename the actor's guild and charge the configured price. */
    record Rename(UUID actor, String name, UUID operationId) implements GuildRequest {
        public Rename {
            Objects.requireNonNull(actor, "actor");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(operationId, "operationId");
        }
    }

    /** Change the actor's guild description and charge the configured price. */
    record Describe(UUID actor, String description, UUID operationId) implements GuildRequest {
        public Describe {
            Objects.requireNonNull(actor, "actor");
            Objects.requireNonNull(description, "description");
            Objects.requireNonNull(operationId, "operationId");
        }
    }

    /** Disband the actor's guild and refund the configured share of the recorded price. */
    record Disband(UUID actor, UUID operationId) implements GuildRequest {
        public Disband {
            Objects.requireNonNull(actor, "actor");
            Objects.requireNonNull(operationId, "operationId");
        }
    }

    /** Invite a player to the actor's guild. */
    record Invite(UUID actor, UUID target) implements GuildRequest {
        public Invite {
            Objects.requireNonNull(actor, "actor");
            Objects.requireNonNull(target, "target");
        }
    }

    /** Accept a pending invite. */
    record Accept(UUID actor, UUID guildId) implements GuildRequest {
        public Accept {
            Objects.requireNonNull(actor, "actor");
            Objects.requireNonNull(guildId, "guildId");
        }
    }

    /** Discard a pending invite. */
    record Decline(UUID actor, UUID guildId) implements GuildRequest {
        public Decline {
            Objects.requireNonNull(actor, "actor");
            Objects.requireNonNull(guildId, "guildId");
        }
    }

    /** Leave the actor's guild. The owner cannot. */
    record Leave(UUID actor) implements GuildRequest {
        public Leave {
            Objects.requireNonNull(actor, "actor");
        }
    }

    /** Remove a member from the actor's guild. Owner only. */
    record Kick(UUID actor, UUID target) implements GuildRequest {
        public Kick {
            Objects.requireNonNull(actor, "actor");
            Objects.requireNonNull(target, "target");
        }
    }

    /** Move ownership to another member. Owner only. */
    record Transfer(UUID actor, UUID target) implements GuildRequest {
        public Transfer {
            Objects.requireNonNull(actor, "actor");
            Objects.requireNonNull(target, "target");
        }
    }
}
