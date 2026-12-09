package com.dave.nusacore.core.quest;

/**
 * Whether the sidebar can show quest rows, and if not, why.
 *
 * <p>This is separate from an empty tracker: "no active quest" is a fact worth a line, while a missing permission or
 * an unreadable database must not read like a player who has nothing to do.
 */
public enum QuestHudState {
    /** The viewer may not read quests, or the panel is cleared. */
    HIDDEN,
    /** Quest storage has not finished loading. */
    LOADING,
    /** Quest storage could not be read this session. */
    UNAVAILABLE,
    /** The list is current, empty or not. */
    READY
}