package com.dave.nusacore.network;

import com.dave.nusacore.core.claim.ClaimMenuView;
import com.dave.nusacore.core.claim.MenuAction;
import com.dave.nusacore.core.claim.TrustedPermission;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Versioned, bounded server snapshot. Action requests must match its location and revision.
 *
 * <p>Breaking layouts use a new channel, because a version field cannot protect an older decoder from a new layout.
 * The server never kicks a player for a client it cannot talk to.
 *
 * <p>Every field is bounded on the wire. The trusted list is capped at {@link #MAX_TRUSTED} entries, each name at
 * {@link ClaimMenuView.TrustedEntry#MAX_NAME}, and permissions travel as a mask so an unknown token can never be
 * introduced by a modified client.
 */
public record ClaimMenuPayload(
        int protocolVersion,
        long menuId,
        boolean open,
        String dimension,
        int chunkX,
        int chunkZ,
        ClaimMenuView view,
        long revision) implements CustomPacketPayload {

    /** Most trusted players one snapshot may carry; the screen shows what fits, the rest is a counter. */
    public static final int MAX_TRUSTED = ClaimMenuView.MAX_TRUSTED;
    public static final int MAX_OWNER = 64;

    public static final Type<ClaimMenuPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("nusacore", "claim_menu_v3"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ClaimMenuPayload> CODEC = StreamCodec.of(
            (buf, value) -> {
                buf.writeVarInt(value.protocolVersion());
                buf.writeLong(value.menuId());
                buf.writeBoolean(value.open());
                buf.writeUtf(value.dimension(), 256);
                buf.writeInt(value.chunkX());
                buf.writeInt(value.chunkZ());
                ClaimMenuView view = value.view();
                buf.writeByte(view.status().ordinal());
                buf.writeUtf(view.owner(), MAX_OWNER);
                buf.writeVarInt(view.ownedClaimCount());
                buf.writeBoolean(view.canManage());
                buf.writeByte(mask(view.viewerScopes()));
                buf.writeLong(view.createdAtEpochSecond());
                buf.writeLong(view.expiresAtEpochSecond() == null ? 0L : view.expiresAtEpochSecond());
                buf.writeByte(view.trusted().size());
                for (ClaimMenuView.TrustedEntry entry : view.trusted()) {
                    buf.writeUtf(entry.name(), ClaimMenuView.TrustedEntry.MAX_NAME);
                    buf.writeByte(mask(entry.scopes()));
                    buf.writeBoolean(entry.online());
                    buf.writeUUID(entry.playerId());
                }
                int actions = 0;
                for (MenuAction action : view.allowedActions()) actions |= 1 << action.ordinal();
                buf.writeByte(actions);
                buf.writeUtf(view.readinessReason(), 128);
                buf.writeLong(value.revision());
            }, buf -> {
                int protocolVersion = buf.readVarInt();
                long id = buf.readLong();
                boolean open = buf.readBoolean();
                String dimension = buf.readUtf(256);
                int x = buf.readInt();
                int z = buf.readInt();
                int state = buf.readUnsignedByte();
                if (state >= ClaimMenuView.Status.values().length) throw new IllegalArgumentException("Invalid menu state");
                String owner = buf.readUtf(MAX_OWNER);
                int ownedClaimCount = buf.readVarInt();
                boolean canManage = buf.readBoolean();
                Set<TrustedPermission> viewerScopes = unmask(buf.readUnsignedByte());
                long createdAt = buf.readLong();
                long expiresAt = buf.readLong();
                int trustedCount = buf.readUnsignedByte();
                if (trustedCount > MAX_TRUSTED) throw new IllegalArgumentException("Too many trusted entries");
                List<ClaimMenuView.TrustedEntry> trusted = new ArrayList<>(trustedCount);
                for (int i = 0; i < trustedCount; i++) {
                    trusted.add(new ClaimMenuView.TrustedEntry(buf.readUtf(ClaimMenuView.TrustedEntry.MAX_NAME),
                            unmask(buf.readUnsignedByte()), buf.readBoolean(), buf.readUUID()));
                }
                int actionMask = buf.readUnsignedByte();
                if ((actionMask >>> MenuAction.values().length) != 0) {
                    throw new IllegalArgumentException("Invalid action mask");
                }
                Set<MenuAction> actions = EnumSet.noneOf(MenuAction.class);
                for (MenuAction action : MenuAction.values()) {
                    if ((actionMask & (1 << action.ordinal())) != 0) actions.add(action);
                }
                String reason = buf.readUtf(128);
                long revision = buf.readLong();
                return new ClaimMenuPayload(protocolVersion, id, open, dimension, x, z,
                        new ClaimMenuView(ClaimMenuView.Status.values()[state], owner, x, z, createdAt,
                                expiresAt == 0L ? null : expiresAt, trusted, viewerScopes, ownedClaimCount,
                                canManage, actions, reason), revision);
            });

    public ClaimMenuPayload {
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(view, "view");
        if (dimension.length() > 256 || menuId < 1 || revision < 1) {
            throw new IllegalArgumentException("Invalid menu snapshot");
        }
        if (view.chunkX() != chunkX || view.chunkZ() != chunkZ) {
            throw new IllegalArgumentException("Menu view describes a different chunk than the envelope");
        }
        if (view.trusted().size() > MAX_TRUSTED) throw new IllegalArgumentException("Too many trusted entries");
    }

    /** True when this snapshot was written by the protocol this build understands. */
    public boolean isCurrentProtocol() {
        return protocolVersion == ClaimMenuProtocol.PROTOCOL_VERSION;
    }

    /** The full mask for every access permission, used when the viewer owns the claim. */
    public static int allScopesMask() {
        return mask(EnumSet.allOf(TrustedPermission.class));
    }

    static int mask(Set<TrustedPermission> scopes) {
        int mask = 0;
        for (TrustedPermission scope : scopes) {
            mask |= 1 << scope.ordinal();
        }
        return mask;
    }

    static Set<TrustedPermission> unmask(int mask) {
        if ((mask & ~allScopesMask()) != 0) throw new IllegalArgumentException("Invalid scope mask");
        Set<TrustedPermission> scopes = EnumSet.noneOf(TrustedPermission.class);
        for (TrustedPermission scope : TrustedPermission.values()) {
            if ((mask & (1 << scope.ordinal())) != 0) scopes.add(scope);
        }
        return scopes;
    }

    @Override public Type<ClaimMenuPayload> type() { return TYPE; }
}
