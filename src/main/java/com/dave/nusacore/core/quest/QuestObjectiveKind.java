package com.dave.nusacore.core.quest;

/**
 * The activities a quest can count.
 *
 * <p>This list is deliberately short. A kind is only here if the server can actually observe the event and attribute
 * it to a player, so a quest can never promise progress that nothing feeds. Anything the server does not observe is
 * counted through {@link #ADMIN}, which an administrator advances by command and which is honest about being manual.
 *
 * <p>GQ-010 allows one activity to advance a personal quest and a guild quest at once. That falls out of the design:
 * a signal is matched against every active definition whose kind and subject agree, so two scopes can both move
 * without the event being counted twice for the same quest.
 */
public enum QuestObjectiveKind {
    /** A block a player broke. The subject is a block id, or empty for any block. */
    BLOCK_BREAK,

    /** A living entity a player killed. The subject is an entity type id, or empty for any entity. */
    ENTITY_KILL,

    /**
     * Progress granted by an administrator.
     *
     * <p>Used for an activity NusaCore does not observe, and for setting up a demonstration. It is not a substitute
     * for a real listener: a quest built on it only advances when someone runs the command.
     */
    ADMIN
}