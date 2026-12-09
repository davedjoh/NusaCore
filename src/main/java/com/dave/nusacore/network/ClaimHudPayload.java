package com.dave.nusacore.network;

import com.dave.nusacore.core.claim.ClaimMenuView;
import com.dave.nusacore.core.claim.LandHudView;
import com.dave.nusacore.core.currency.CurrencyHudState;
import com.dave.nusacore.core.quest.QuestHudState;
import com.dave.nusacore.core.quest.QuestObjectiveKind;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The NusaCore sidebar snapshot: land status, one detail line, the viewer's claim count, an optional Scrip row, and
 * the quests the tracker chose.
 *
 * <p>Sent only when the answer changes. The only wallet value it can carry is the recipient's own balance, and the only
 * quests it can carry are the recipient's own, already reduced to a title and a count.
 */
public record ClaimHudPayload(
        int protocolVersion,
        String dimension,
        int chunkX,
        int chunkZ,
        ClaimMenuView.Status status,
        String detail,
        int ownedClaimCount,
        CurrencyHudState currencyState,
        long scripBalance,
        QuestHudState questState,
        List<TrackedQuest> quests) implements CustomPacketPayload {

    /** Most quest rows the sidebar shows; the tracker already caps itself, this is the wire's own guard. */
    public static final int MAX_TRACKED = 3;
    public static final int MAX_TITLE = 48;

    public static final Type<ClaimHudPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("nusacore", "sidebar_v3"));

    /** One quest row: title, count, target and the flags the sidebar draws. */
    public record TrackedQuest(String title, long progress, long target, byte kind, boolean daily, boolean guild,
            boolean contract) {
        public TrackedQuest {
            Objects.requireNonNull(title, "title");
            if (title.isEmpty() || title.length() > MAX_TITLE) throw new IllegalArgumentException("Bad quest title");
            if (target < 1) throw new IllegalArgumentException("A tracked quest needs a target");
            if (progress < 0 || progress > target) throw new IllegalArgumentException("Progress out of range");
            if (kind < 0 || kind >= QuestObjectiveKind.values().length) {
                throw new IllegalArgumentException("Bad quest kind");
            }
        }

        /** Progress as a percentage, for the bar. */
        public int percent() {
            return (int) Math.min(100L, progress * 100L / target);
        }
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, ClaimHudPayload> CODEC = StreamCodec.of(
            (buf, value) -> {
                buf.writeVarInt(value.protocolVersion());
                buf.writeUtf(value.dimension(), 256);
                buf.writeInt(value.chunkX());
                buf.writeInt(value.chunkZ());
                buf.writeByte(value.status().ordinal());
                buf.writeUtf(value.detail(), LandHudView.Chip.MAX_DETAIL);
                buf.writeVarInt(value.ownedClaimCount());
                buf.writeByte(value.currencyState().ordinal());
                if (value.currencyState() == CurrencyHudState.READY) buf.writeLong(value.scripBalance());
                buf.writeByte(value.questState().ordinal());
                if (value.questState() == QuestHudState.READY) {
                    buf.writeByte(value.quests().size());
                    for (TrackedQuest quest : value.quests()) {
                        buf.writeUtf(quest.title(), MAX_TITLE);
                        buf.writeLong(quest.progress());
                        buf.writeLong(quest.target());
                        buf.writeByte(quest.kind());
                        buf.writeByte((quest.daily() ? 1 : 0) | (quest.guild() ? 2 : 0) | (quest.contract() ? 4 : 0));
                    }
                }
            }, buf -> {
                int protocolVersion = buf.readVarInt();
                String dimension = buf.readUtf(256);
                int x = buf.readInt();
                int z = buf.readInt();
                int state = buf.readUnsignedByte();
                if (state >= ClaimMenuView.Status.values().length) throw new IllegalArgumentException("Invalid HUD state");
                String detail = buf.readUtf(LandHudView.Chip.MAX_DETAIL);
                int owned = buf.readVarInt();
                if (owned < 0) throw new IllegalArgumentException("Negative claim count");
                int currencyStateId = buf.readUnsignedByte();
                if (currencyStateId >= CurrencyHudState.values().length) {
                    throw new IllegalArgumentException("Invalid currency HUD state");
                }
                var currencyState = CurrencyHudState.values()[currencyStateId];
                long scripBalance = currencyState == CurrencyHudState.READY ? buf.readLong() : 0L;
                int questStateId = buf.readUnsignedByte();
                if (questStateId >= QuestHudState.values().length) {
                    throw new IllegalArgumentException("Invalid quest HUD state");
                }
                var questState = QuestHudState.values()[questStateId];
                List<TrackedQuest> quests = new ArrayList<>();
                if (questState == QuestHudState.READY) {
                    int count = buf.readUnsignedByte();
                    if (count > MAX_TRACKED) throw new IllegalArgumentException("Too many tracked quests");
                    for (int index = 0; index < count; index++) {
                        String title = buf.readUtf(MAX_TITLE);
                        long progress = buf.readLong();
                        long target = buf.readLong();
                        int kind = buf.readUnsignedByte();
                        int flags = buf.readUnsignedByte();
                        quests.add(new TrackedQuest(title, progress, target, (byte) kind,
                                (flags & 1) != 0, (flags & 2) != 0, (flags & 4) != 0));
                    }
                }
                return new ClaimHudPayload(protocolVersion, dimension, x, z,
                        ClaimMenuView.Status.values()[state], detail, owned, currencyState, scripBalance,
                        questState, quests);
            });

    public ClaimHudPayload {
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(detail, "detail");
        Objects.requireNonNull(currencyState, "currencyState");
        Objects.requireNonNull(questState, "questState");
        quests = List.copyOf(quests);
        if (dimension.length() > 256) throw new IllegalArgumentException("Invalid dimension");
        if (detail.length() > LandHudView.Chip.MAX_DETAIL) throw new IllegalArgumentException("Detail too long");
        if (ownedClaimCount < 0) throw new IllegalArgumentException("Negative claim count");
        if (scripBalance < 0) throw new IllegalArgumentException("Negative Scrip balance");
        if (currencyState != CurrencyHudState.READY && scripBalance != 0) {
            throw new IllegalArgumentException("A non-ready currency state cannot carry a balance");
        }
        if (quests.size() > MAX_TRACKED) throw new IllegalArgumentException("Too many tracked quests");
        if (questState != QuestHudState.READY && !quests.isEmpty()) {
            throw new IllegalArgumentException("Only a ready tracker can carry quests");
        }
        if (dimension.isEmpty() && (chunkX != 0 || chunkZ != 0 || status != ClaimMenuView.Status.UNKNOWN
                || !detail.isEmpty() || ownedClaimCount != 0 || currencyState != CurrencyHudState.HIDDEN
                || questState != QuestHudState.HIDDEN)) {
            throw new IllegalArgumentException("A cleared sidebar cannot carry player data");
        }
    }

    /** A payload from before quest tracking existed; it carries a hidden tracker. */
    public ClaimHudPayload(int protocolVersion, String dimension, int chunkX, int chunkZ, ClaimMenuView.Status status,
            String detail, int ownedClaimCount, CurrencyHudState currencyState, long scripBalance) {
        this(protocolVersion, dimension, chunkX, chunkZ, status, detail, ownedClaimCount, currencyState, scripBalance,
                QuestHudState.HIDDEN, List.of());
    }

    public static ClaimHudPayload cleared() {
        return new ClaimHudPayload(ClaimMenuProtocol.SIDEBAR_PROTOCOL_VERSION, "", 0, 0,
                ClaimMenuView.Status.UNKNOWN, "", 0, CurrencyHudState.HIDDEN, 0L, QuestHudState.HIDDEN, List.of());
    }

    public boolean isCleared() {
        return dimension.isEmpty();
    }

    public boolean isCurrentProtocol() {
        return protocolVersion == ClaimMenuProtocol.SIDEBAR_PROTOCOL_VERSION;
    }

    @Override public Type<ClaimHudPayload> type() { return TYPE; }
}