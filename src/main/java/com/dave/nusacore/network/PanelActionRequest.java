package com.dave.nusacore.network;

import com.dave.nusacore.core.panel.PanelAction;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.Objects;

/**
 * One intent from a panel page: a guild action, a tax action, a claim action, a payment, or a contract move, with the
 * target it applies to.
 *
 * <p>Bounded input only. The target is a player name, a guild name, a new description, or a claim key depending on the
 * action; every semantic check — whether the viewer may act, whether the role applies, what the price is — runs on the
 * server against the state it is about to write.
 */
public record PanelActionRequest(int protocolVersion, long menuId, long revision, long requestId, byte action,
        String target) implements CustomPacketPayload {

    /**
     * Longest target. A contract publish carries its kind, numbers, subject and title in one string, which is longer
     * than a guild description; the field is length-prefixed, so raising it is wire-safe.
     */
    public static final int MAX_TARGET = 192;

    public static final Type<PanelActionRequest> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("nusacore", "panel_action_v1"));

    public static final StreamCodec<RegistryFriendlyByteBuf, PanelActionRequest> CODEC = StreamCodec.of(
            (buf, value) -> {
                buf.writeVarInt(value.protocolVersion());
                buf.writeLong(value.menuId());
                buf.writeLong(value.revision());
                buf.writeLong(value.requestId());
                buf.writeByte(value.action());
                buf.writeUtf(value.target(), MAX_TARGET);
            }, buf -> new PanelActionRequest(buf.readVarInt(), buf.readLong(), buf.readLong(), buf.readLong(),
                    buf.readByte(), buf.readUtf(MAX_TARGET)));

    public PanelActionRequest {
        Objects.requireNonNull(target, "target");
        if (target.length() > MAX_TARGET) throw new IllegalArgumentException("Oversized target");
        if (menuId < 1 || revision < 1 || requestId < 1) throw new IllegalArgumentException("Bad request identity");
        if (action < 0 || action >= PanelAction.values().length) throw new IllegalArgumentException("Bad action");
    }

    public PanelAction actionKind() {
        return PanelAction.of(action);
    }

    /** True when the request is well formed enough to answer; the page decides the rest. */
    public boolean valid() {
        if (protocolVersion != PanelProtocol.ACTION_VERSION) return false;
        PanelAction kind = actionKind();
        if (kind.needsName() && !target.matches("[A-Za-z0-9_]{1,16}")) return false;
        if (kind.needsText() && (target.isBlank() || target.length() > MAX_TARGET)) return false;
        return true;
    }

    @Override public Type<PanelActionRequest> type() { return TYPE; }
}
