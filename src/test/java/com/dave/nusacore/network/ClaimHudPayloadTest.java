package com.dave.nusacore.network;

import com.dave.nusacore.core.claim.ClaimMenuView;
import com.dave.nusacore.core.currency.CurrencyHudState;
import com.dave.nusacore.core.quest.QuestHudState;
import com.dave.nusacore.core.quest.QuestObjectiveKind;

import io.netty.buffer.Unpooled;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ClaimHudPayloadTest {

    @Test
    void theSidebarRoundTripsTheTrackedQuestsAndTheirFlags() {
        var quest = new ClaimHudPayload.TrackedQuest("Harian batu", 3, 10,
                (byte) QuestObjectiveKind.BLOCK_BREAK.ordinal(), true, false, false);
        var contract = new ClaimHudPayload.TrackedQuest("Antar apel", 1, 4,
                (byte) QuestObjectiveKind.ITEM_PICKUP.ordinal(), false, false, true);
        var original = payload(QuestHudState.READY, List.of(quest, contract));

        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), null);
        try {
            ClaimHudPayload.CODEC.encode(buf, original);
            var decoded = ClaimHudPayload.CODEC.decode(buf);
            assertEquals(original, decoded);
            assertEquals(30, decoded.quests().get(0).percent());
            assertTrue(decoded.quests().get(0).daily());
            assertTrue(decoded.quests().get(1).contract());
        } finally {
            buf.release();
        }
    }

    @Test
    void onlyAReadyTrackerMayCarryQuests() {
        var quest = new ClaimHudPayload.TrackedQuest("Batu", 1, 10, (byte) 0, false, false, false);
        assertThrows(IllegalArgumentException.class, () -> payload(QuestHudState.LOADING, List.of(quest)));
    }

    private static ClaimHudPayload payload(QuestHudState state, List<ClaimHudPayload.TrackedQuest> quests) {
        return new ClaimHudPayload(ClaimMenuProtocol.SIDEBAR_PROTOCOL_VERSION, "minecraft:overworld", 1, 2,
                ClaimMenuView.Status.WILDERNESS, "tidak diklaim", 0, CurrencyHudState.READY, 12, state, quests);
    }
}