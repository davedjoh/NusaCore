package com.dave.nusacore.core.quest;

/**
 * Who owns a quest's progress (GQ-004).
 *
 * <p>A personal quest tracks one player and is available to a player with no guild. A guild quest tracks the guild and
 * records which members contributed, which is what GQ-033 and GQ-030 need in order to decide eligibility and shares.
 */
public enum QuestScope {
    /** Progress belongs to one player. */
    PERSONAL,

    /** Progress belongs to one guild; members contribute to it. */
    GUILD
}