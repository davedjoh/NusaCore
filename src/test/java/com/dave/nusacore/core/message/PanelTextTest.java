package com.dave.nusacore.core.message;

import com.dave.nusacore.core.guild.GuildResult;
import com.dave.nusacore.core.tax.TaxResult;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Every guild and tax outcome the panel can receive has an Indonesian sentence.
 *
 * <p>This is the test that stops a new status from reaching a player as a raw key. It walks the enums rather than a
 * hand-written list, so adding a status without copy fails here instead of on a live server.
 */
class PanelTextTest {
    @Test
    void everyGuildOutcomeHasASentence() {
        for (GuildResult.Status status : GuildResult.Status.values()) {
            String key = PanelText.guildKey(status);
            assertTrue(PanelText.hasText(key), "no panel text for " + status);
        }
    }

    @Test
    void everyTaxOutcomeHasASentence() {
        for (TaxResult.Status status : TaxResult.Status.values()) {
            String key = PanelText.taxKey(status);
            assertTrue(PanelText.hasText(key), "no panel text for " + status);
        }
    }

    @Test
    void aSentenceFillsItsPlaceholders() {
        String created = PanelText.result(PanelText.guildKey(GuildResult.Status.CREATED), "Nusa", 500L).orElseThrow();
        assertTrue(created.contains("Nusa"), created);
        assertTrue(created.contains("500"), created);
        assertFalse(created.contains("%s"), created);

        String paid = PanelText.result(PanelText.taxKey(TaxResult.Status.PAID), 120L).orElseThrow();
        assertTrue(paid.contains("120"), paid);
        assertFalse(paid.contains("%s"), paid);
    }

    @Test
    void anOutcomeThatNeedsNoArgumentsStillRenders() {
        assertTrue(PanelText.result(PanelText.guildKey(GuildResult.Status.OWNER_CANNOT_LEAVE)).isPresent());
        assertTrue(PanelText.result(PanelText.taxKey(TaxResult.Status.SETTLED)).isPresent());
    }

    @Test
    void anUnknownKeyIsReportedAsMissingRatherThanRenderedRaw() {
        assertTrue(PanelText.result("nusacore.panel.guild.not_a_status").isEmpty());
        assertTrue(PanelText.result(null).isEmpty());
    }

    @Test
    void thePanelTemplatesTakeTheArgumentsTheirCallersPass() {
        assertEquals("4 anggota", String.format(PanelText.GUILD_MEMBER_COUNT, 4));
        assertEquals("chunk 12, -4", String.format(PanelText.CLAIM_CHUNK, 12, -4));
        assertEquals("Dibuat 1 Jan 2026", String.format(PanelText.CLAIM_CREATED, "1 Jan 2026"));
        assertFalse(PanelText.FORM_HINT.isBlank());
        assertFalse(PanelText.UNSUPPORTED.isBlank());
        assertFalse(PanelText.GUILD_TARGET_HINT.isBlank());
    }

    @Test
    void aClaimKeyBecomesTheCoordinatesAPlayerRecognises() {
        assertEquals("12,-4", PanelText.claimLabel("minecraft:overworld@12,-4"));
        assertEquals("?", PanelText.claimLabel(""));
    }

    @Test
    void everyContractOutcomeHasASentence() {
        for (var status : List.of(com.dave.nusacore.core.quest.QuestResult.Status.PUBLISHED,
                com.dave.nusacore.core.quest.QuestResult.Status.TAKEN,
                com.dave.nusacore.core.quest.QuestResult.Status.RELEASED,
                com.dave.nusacore.core.quest.QuestResult.Status.CANCELLED,
                com.dave.nusacore.core.quest.QuestResult.Status.NOT_ENOUGH_SCRIP,
                com.dave.nusacore.core.quest.QuestResult.Status.CONTRACT_TAKEN,
                com.dave.nusacore.core.quest.QuestResult.Status.CONTRACT_DONE,
                com.dave.nusacore.core.quest.QuestResult.Status.NOT_TAKER,
                com.dave.nusacore.core.quest.QuestResult.Status.NOT_PUBLISHER,
                com.dave.nusacore.core.quest.QuestResult.Status.OWN_CONTRACT,
                com.dave.nusacore.core.quest.QuestResult.Status.UNKNOWN_QUEST,
                com.dave.nusacore.core.quest.QuestResult.Status.TITLE_INVALID,
                com.dave.nusacore.core.quest.QuestResult.Status.TARGET_INVALID,
                com.dave.nusacore.core.quest.QuestResult.Status.REWARD_INVALID,
                com.dave.nusacore.core.quest.QuestResult.Status.NOT_READY,
                com.dave.nusacore.core.quest.QuestResult.Status.STORAGE_ERROR)) {
            assertTrue(PanelText.hasText(PanelText.questKey(status)), "no panel text for " + status);
        }
        assertTrue(PanelText.hasText(PanelText.questKey("no_permission")));
        assertTrue(PanelText.hasText(PanelText.questKey("ambiguous")));
    }

    @Test
    void aContractSentenceCarriesTheTitleAndTheEscrow() {
        String published = PanelText.result(
                PanelText.questKey(com.dave.nusacore.core.quest.QuestResult.Status.PUBLISHED),
                "Escort the cart", 200L).orElseThrow();
        assertTrue(published.contains("Escort the cart"), published);
        assertTrue(published.contains("200"), published);
        assertFalse(published.contains("%s"), published);

        assertEquals("Hancurkan blok", PanelText.kindLabel(
                com.dave.nusacore.core.quest.QuestObjectiveKind.BLOCK_BREAK));
    }

    @Test
    void aRewardChipNamesPointsScripAndItems() {
        var reward = com.dave.nusacore.core.quest.QuestReward.personal(50, 0, java.util.List.of());
        assertEquals("50 PP", PanelText.reward(reward, false));
        assertEquals("", PanelText.reward(com.dave.nusacore.core.quest.QuestReward.none(), false));
    }
}
