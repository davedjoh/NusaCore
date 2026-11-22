package com.dave.nusacore.core.message;

import com.dave.nusacore.core.quest.QuestDefinition;
import com.dave.nusacore.core.quest.QuestResult;

import net.minecraft.network.chat.Component;

/**
 * Renders a {@link QuestResult} as player-facing text.
 *
 * <p>Every status has exactly one sentence, so a command does not build its own wording and a new status cannot ship
 * without text. The rendering lives here rather than on the enum so the enum stays free of Minecraft types.
 */
public final class QuestText {

    private QuestText() {
    }

    /** One line for a quest result. */
    public static Component of(QuestResult result) {
        String title = result.quest() == null ? "" : result.quest().title();
        String detail = result.detail() == null ? "" : result.detail();
        return switch (result.status()) {
            case DEFINED -> MessageText.component(Messages.QUEST_DEFINED, title);
            case DELETED -> MessageText.component(Messages.QUEST_DELETED);
            case PROGRESSED -> MessageText.component(Messages.QUEST_PROGRESSED, title, result.amount());
            case COMPLETED -> MessageText.component(Messages.QUEST_COMPLETED, title);
            case ALREADY_REWARDED -> MessageText.component(Messages.QUEST_ALREADY_REWARDED, title);
            case ALREADY_COMPLETE -> MessageText.component(Messages.QUEST_ALREADY_COMPLETE, title);
            case NOT_READY -> MessageText.component("unavailable".equals(detail)
                    ? Messages.QUEST_STORAGE_UNAVAILABLE : Messages.QUEST_STORAGE_LOADING);
            case STORAGE_ERROR -> MessageText.component(Messages.QUEST_STORAGE_ERROR);
            case NO_MATCH -> MessageText.component(Messages.QUEST_NO_MATCH);
            case UNKNOWN_QUEST -> MessageText.component(Messages.QUEST_UNKNOWN);
            case TITLE_INVALID -> MessageText.component(Messages.QUEST_TITLE_INVALID);
            case TARGET_INVALID -> MessageText.component(Messages.QUEST_TARGET_INVALID);
            case REWARD_INVALID -> MessageText.component(Messages.QUEST_REWARD_INVALID, detail);
            case GUILD_QUEST_NEEDS_GP -> MessageText.component(Messages.QUEST_GUILD_NEEDS_GP);
            case NO_GUILD -> MessageText.component(Messages.QUEST_NO_GUILD);
            case NOT_A_MEMBER -> MessageText.component(Messages.QUEST_NOT_A_MEMBER);
            case BELOW_THRESHOLD -> MessageText.component(Messages.QUEST_BELOW_THRESHOLD);
            case AMOUNT_INVALID -> MessageText.component(Messages.QUEST_AMOUNT_INVALID);
        };
    }

    /** One line describing a definition in a list. */
    public static Component listEntry(QuestDefinition definition) {
        return Messages.questListEntry(definition.title(), definition.target(), definition.scope().name());
    }
}
