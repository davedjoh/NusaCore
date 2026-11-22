package com.dave.nusacore.network;

import com.dave.nusacore.core.claim.ClaimMenuView;
import com.dave.nusacore.core.claim.LandHudView;
import com.dave.nusacore.core.currency.CurrencyHudState;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.Objects;

/**
 * The NusaCore sidebar snapshot: land status, one detail line, the viewer's claim count, and an optional Scrip row.
 *
 * <p>Sent only when the answer changes. The only wallet value it can carry is the recipient's own balance.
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
        long scripBalance) implements CustomPacketPayload {

    public static final Type<ClaimHudPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("nusacore", "sidebar_v2"));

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
                return new ClaimHudPayload(protocolVersion, dimension, x, z,
                        ClaimMenuView.Status.values()[state], detail, owned, currencyState, scripBalance);
            });

    public ClaimHudPayload {
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(detail, "detail");
        Objects.requireNonNull(currencyState, "currencyState");
        if (dimension.length() > 256) throw new IllegalArgumentException("Invalid dimension");
        if (detail.length() > LandHudView.Chip.MAX_DETAIL) throw new IllegalArgumentException("Detail too long");
        if (ownedClaimCount < 0) throw new IllegalArgumentException("Negative claim count");
        if (scripBalance < 0) throw new IllegalArgumentException("Negative Scrip balance");
        if (currencyState != CurrencyHudState.READY && scripBalance != 0) {
            throw new IllegalArgumentException("A non-ready currency state cannot carry a balance");
        }
        if (dimension.isEmpty() && (chunkX != 0 || chunkZ != 0 || status != ClaimMenuView.Status.UNKNOWN
                || !detail.isEmpty() || ownedClaimCount != 0 || currencyState != CurrencyHudState.HIDDEN)) {
            throw new IllegalArgumentException("A cleared sidebar cannot carry player data");
        }
    }

    public static ClaimHudPayload cleared() {
        return new ClaimHudPayload(ClaimMenuProtocol.SIDEBAR_PROTOCOL_VERSION, "", 0, 0,
                ClaimMenuView.Status.UNKNOWN, "", 0, CurrencyHudState.HIDDEN, 0L);
    }

    public boolean isCleared() {
        return dimension.isEmpty();
    }

    public boolean isCurrentProtocol() {
        return protocolVersion == ClaimMenuProtocol.SIDEBAR_PROTOCOL_VERSION;
    }

    @Override public Type<ClaimHudPayload> type() { return TYPE; }
}
