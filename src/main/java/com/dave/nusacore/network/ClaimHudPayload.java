package com.dave.nusacore.network;

import com.dave.nusacore.core.claim.ClaimMenuView;
import com.dave.nusacore.core.claim.LandHudView;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.Objects;

/**
 * The land HUD chip snapshot: status, one detail line, and the viewer's claim count.
 *
 * <p>Sent only when the answer actually changes for that player (chunk change, ownership or trust change), so a
 * player standing still costs nothing beyond the comparison. It carries no claim location the client could act on,
 * and no trust names.
 */
public record ClaimHudPayload(
        int protocolVersion,
        String dimension,
        int chunkX,
        int chunkZ,
        ClaimMenuView.Status status,
        String detail,
        int ownedClaimCount) implements CustomPacketPayload {

    public static final Type<ClaimHudPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("nusacore", "claim_hud_v1"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ClaimHudPayload> CODEC = StreamCodec.of(
            (buf, value) -> {
                buf.writeVarInt(value.protocolVersion());
                buf.writeUtf(value.dimension(), 256);
                buf.writeInt(value.chunkX());
                buf.writeInt(value.chunkZ());
                buf.writeByte(value.status().ordinal());
                buf.writeUtf(value.detail(), LandHudView.Chip.MAX_DETAIL);
                buf.writeVarInt(value.ownedClaimCount());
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
                return new ClaimHudPayload(protocolVersion, dimension, x, z,
                        ClaimMenuView.Status.values()[state], detail, owned);
            });

    public ClaimHudPayload {
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(detail, "detail");
        if (dimension.length() > 256) throw new IllegalArgumentException("Invalid dimension");
        if (detail.length() > LandHudView.Chip.MAX_DETAIL) throw new IllegalArgumentException("Detail too long");
        if (ownedClaimCount < 0) throw new IllegalArgumentException("Negative claim count");
    }

    public boolean isCurrentProtocol() {
        return protocolVersion == ClaimMenuProtocol.PROTOCOL_VERSION;
    }

    @Override public Type<ClaimHudPayload> type() { return TYPE; }
}