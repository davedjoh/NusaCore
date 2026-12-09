package com.dave.nusacore.core.message;

import com.dave.nusacore.core.quest.QuestDefinition;
import com.dave.nusacore.core.quest.QuestItemReward;
import com.dave.nusacore.core.quest.QuestObjective;
import com.dave.nusacore.core.quest.QuestResult;
import com.dave.nusacore.core.quest.QuestReward;
import com.dave.nusacore.core.quest.QuestScope;

import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Renders a {@link QuestResult} and a quest's details as player-facing text.
 *
 * <p>Every status has exactly one sentence, so a command does not build its own wording and a new status cannot ship
 * without text. The rendering lives here rather than on the enum so the enum stays free of Minecraft types, and every
 * fragment it composes resolves through {@link MessageText} so the wording stays in one place.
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
            case UPDATED -> MessageText.component(Messages.QUEST_UPDATED, title);
            case DELETED -> MessageText.component(Messages.QUEST_DELETED);
            case PROGRESSED -> MessageText.component(Messages.QUEST_PROGRESSED, title, result.amount());
            case COMPLETED -> completed(result.quest());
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
            case PUBLISHED -> MessageText.component(Messages.QUEST_CONTRACT_PUBLISHED, title, result.amount());
            case TAKEN -> MessageText.component(Messages.QUEST_CONTRACT_TAKEN, title);
            case RELEASED -> MessageText.component(Messages.QUEST_CONTRACT_RELEASED, title);
            case CANCELLED -> MessageText.component(Messages.QUEST_CONTRACT_CANCELLED, title);
            case NOT_ENOUGH_SCRIP -> MessageText.component(Messages.QUEST_NOT_ENOUGH_SCRIP, result.amount());
            case CONTRACT_TAKEN -> MessageText.component(Messages.QUEST_CONTRACT_TAKEN_ALREADY, title);
            case CONTRACT_DONE -> MessageText.component(Messages.QUEST_CONTRACT_DONE, title);
            case NOT_TAKER -> MessageText.component(Messages.QUEST_CONTRACT_NOT_TAKER);
            case NOT_PUBLISHER -> MessageText.component(Messages.QUEST_CONTRACT_NOT_PUBLISHER);
            case OWN_CONTRACT -> MessageText.component(Messages.QUEST_CONTRACT_OWN);
        };
    }

    /** One line on the board: what the job asks and what it pays. */
    public static Component boardEntry(QuestDefinition definition) {
        return Messages.questBoardEntry(definition.title(), objectiveSummary(definition.objective()),
                definition.target(), definition.escrow());
    }

    /** One line describing a definition in a list. */
    public static Component listEntry(QuestDefinition definition) {
        return Messages.questListEntry(definition.title(), objectiveSummary(definition.objective()),
                definition.target(), scopeLabel(definition.scope()));
    }

    /** The completion line, naming the quest and what it paid. */
    public static Component completed(QuestDefinition definition) {
        return Messages.questCompleted(definition.title(), rewardSummary(definition));
    }

    /** The transient progress line. The caller caps the figure at the target before showing it. */
    public static Component progress(QuestDefinition definition, long progress) {
        return Messages.questProgress(definition.title(), progress, definition.target());
    }

    /**
     * What the quest pays, in the words a player reads.
     *
     * <p>A guild quest's Scrip and shared items belong to the eligible contributors as a pool, while its GP belongs to
     * the guild, so those are labelled differently. A non-shared item is given to every eligible contributor, which is
     * "each" rather than "shared".
     */
    public static String rewardSummary(QuestDefinition definition) {
        QuestReward reward = definition.reward();
        boolean guild = definition.guildScope();
        List<String> parts = new ArrayList<>();
        if (reward.points() > 0) {
            parts.add(guild ? Messages.questRewardGp(reward.points())
                    : Messages.questRewardPp(reward.points()));
        }
        if (reward.scrip() > 0) {
            parts.add(guild ? Messages.questRewardScripShared(reward.scrip())
                    : Messages.questRewardScrip(reward.scrip()));
        }
        for (QuestItemReward item : reward.items()) {
            if (!guild) {
                parts.add(Messages.questRewardItem(item.count(), item.itemId()));
            } else if (reward.shareItems()) {
                parts.add(Messages.questRewardItemShared(item.count(), item.itemId()));
            } else {
                parts.add(Messages.questRewardItemEach(item.count(), item.itemId()));
            }
        }
        return parts.isEmpty() ? Messages.questRewardNothing()
                : String.join(Messages.questRewardSeparator(), parts);
    }

    /** What the objective asks for, without the target. */
    public static String objectiveSummary(QuestObjective objective) {
        String subject = objective.subject();
        return switch (objective.kind()) {
            case BLOCK_BREAK -> subject.isEmpty() ? Messages.questObjectiveBreakAny()
                    : Messages.questObjectiveBreak(subject);
            case ENTITY_KILL -> subject.isEmpty() ? Messages.questObjectiveKillAny()
                    : Messages.questObjectiveKill(subject);
            case BLOCK_PLACE -> subject.isEmpty() ? Messages.questObjectivePlaceAny()
                    : Messages.questObjectivePlace(subject);
            case ITEM_CRAFT -> subject.isEmpty() ? Messages.questObjectiveCraftAny()
                    : Messages.questObjectiveCraft(subject);
            case ITEM_PICKUP -> subject.isEmpty() ? Messages.questObjectivePickupAny()
                    : Messages.questObjectivePickup(subject);
            case ITEM_CONSUME -> subject.isEmpty() ? Messages.questObjectiveConsumeAny()
                    : Messages.questObjectiveConsume(subject);
            case ENTITY_BREED -> subject.isEmpty() ? Messages.questObjectiveBreedAny()
                    : Messages.questObjectiveBreed(subject);
            case ADMIN -> Messages.questObjectiveAdmin();
        };
    }

    /** The scope in the lower-case form the commands accept. */
    public static String scopeLabel(QuestScope scope) {
        return scope.name().toLowerCase(Locale.ROOT);
    }
}
