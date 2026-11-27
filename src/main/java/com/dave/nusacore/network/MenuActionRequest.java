package com.dave.nusacore.network;

import com.dave.nusacore.core.claim.ClaimKey;
import com.dave.nusacore.core.claim.MenuAction;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.Objects;
import java.util.UUID;

/** Bounded input only. Semantic checks also run in the server handler, never just in the UI. */
public record MenuActionRequest(int protocolVersion, long menuId, long revision, long requestId,
        String dimension, int chunkX, int chunkZ, MenuAction action, String target, int scopeMask)
        implements CustomPacketPayload {
    public static final Type<MenuActionRequest> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("nusacore", "claim_menu_action_v1"));
    public static final int MAX_TARGET = 36;

    public static final StreamCodec<RegistryFriendlyByteBuf, MenuActionRequest> CODEC = StreamCodec.of(
            (buf, value) -> {
                buf.writeVarInt(value.protocolVersion());
                buf.writeLong(value.menuId());
                buf.writeLong(value.revision());
                buf.writeLong(value.requestId());
                buf.writeUtf(value.dimension(), 256);
                buf.writeInt(value.chunkX());
                buf.writeInt(value.chunkZ());
                buf.writeByte(value.action() == null ? 255 : value.action().ordinal());
                buf.writeUtf(value.target(), MAX_TARGET);
                buf.writeVarInt(value.scopeMask());
            }, buf -> {
                int version = buf.readVarInt();
                long menu = buf.readLong();
                long revision = buf.readLong();
                long request = buf.readLong();
                String dimension = buf.readUtf(256);
                int x = buf.readInt();
                int z = buf.readInt();
                int action = buf.readUnsignedByte();
                return new MenuActionRequest(version, menu, revision, request, dimension, x, z,
                        action < MenuAction.values().length ? MenuAction.values()[action] : null,
                        buf.readUtf(MAX_TARGET), buf.readVarInt());
            });

    public MenuActionRequest {
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(target, "target");
        if (dimension.length() > 256 || target.length() > MAX_TARGET) {
            throw new IllegalArgumentException("Oversized action request");
        }
    }

    public boolean valid() {
        if (protocolVersion != ClaimMenuProtocol.ACTION_VERSION || menuId < 1 || revision < 1 || requestId < 1
                || action == null || dimension.length() > ClaimKey.MAX_DIMENSION_LENGTH
                || !dimension.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) return false;
        return switch (action) {
            case CLAIM, UNCLAIM, REMOVE_ADMIN -> target.isEmpty() && scopeMask == 0;
            case TRUST -> scopeMask >= 1 && scopeMask <= 7
                    && (target.matches("[A-Za-z0-9_]{1,16}") || targetUuid() != null);
            case UNTRUST -> scopeMask >= 0 && scopeMask <= 7 && targetUuid() != null;
        };
    }

    public UUID targetUuid() {
        if (target.length() != 36) return null;
        try {
            UUID id = UUID.fromString(target);
            return id.toString().equalsIgnoreCase(target) ? id : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    public ClaimKey key() { return ClaimKey.fromChunk(dimension, chunkX, chunkZ); }

    @Override public Type<MenuActionRequest> type() { return TYPE; }
}
