package com.dave.nusacore.core.guild;

/**
 * The two roles a guild has in the first version (GQ-019).
 *
 * <p>There is no officer role yet: the decision log defers it to a later update. The stored form is the enum name,
 * which the database also constrains, so a row the code cannot read cannot be written either.
 */
public enum GuildRole {
    /** The only role that may rename, re-describe, kick, transfer ownership, or disband. */
    OWNER,

    /** May invite, leave, and read the guild. Cannot kick, transfer, or disband. */
    MEMBER
}
