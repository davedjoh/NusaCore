package com.dave.nusacore.network;

import com.dave.nusacore.core.claim.MenuAction;
import io.netty.buffer.Unpooled;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class MenuActionPayloadTest {
    private static final String TARGET = UUID.randomUUID().toString();

    private MenuActionRequest request(MenuAction action, String target, int mask) {
        return new MenuActionRequest(ClaimMenuProtocol.ACTION_VERSION, 12, 3, 27, "minecraft:overworld", -4, 8,
                action, target, mask);
    }

    @Test void roundTripsEveryActionAndKeepsCorrelationAndUuid() {
        for (MenuAction action : MenuAction.values()) {
            var original = request(action, action == MenuAction.TRUST || action == MenuAction.UNTRUST ? TARGET : "",
                    action == MenuAction.TRUST ? 7 : 0);
            var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), null);
            try {
                MenuActionRequest.CODEC.encode(buf, original);
                assertTrue(buf.readableBytes() < 128);
                var decoded = MenuActionRequest.CODEC.decode(buf);
                assertEquals(original, decoded);
                assertTrue(decoded.valid());
                assertEquals(0, buf.readableBytes());
            } finally { buf.release(); }
        }
    }

    @Test void rejectsInvalidTargetAndScopeCombinations() {
        for (String target : List.of("", "has spaces", "ab\nc", "x".repeat(17), "bad/command", "§color")) {
            assertFalse(request(MenuAction.TRUST, target, 7).valid(), target);
        }
        assertFalse(request(MenuAction.UNTRUST, "PlayerName", 0).valid());
        assertFalse(request(MenuAction.CLAIM, TARGET, 0).valid());
        assertFalse(request(MenuAction.UNCLAIM, "", 1).valid());
        assertFalse(request(MenuAction.TRUST, "River", 0).valid());
        assertFalse(request(MenuAction.TRUST, "River", 8).valid());
        assertFalse(request(MenuAction.UNTRUST, TARGET, -1).valid());
        assertFalse(request(MenuAction.UNTRUST, TARGET, 8).valid());
        assertFalse(request(null, "", 0).valid());
        assertTrue(request(MenuAction.TRUST, "River_123", 1).valid());
        assertTrue(request(MenuAction.TRUST, TARGET, 7).valid());
        assertTrue(request(MenuAction.UNTRUST, TARGET, 0).valid());
        assertTrue(request(MenuAction.UNTRUST, TARGET, 5).valid());
    }

    @Test void rejectsInvalidEnvelopeWithoutConstructingAClaimKey() {
        for (String dimension : List.of("", "overworld", "Minecraft:overworld", "x:" + "x".repeat(128))) {
            var request = new MenuActionRequest(1, 1, 1, 1, dimension, 0, 0, MenuAction.CLAIM, "", 0);
            assertFalse(request.valid());
        }
        assertFalse(new MenuActionRequest(2, 1, 1, 1, "minecraft:overworld", 0, 0, MenuAction.CLAIM, "", 0).valid());
        assertFalse(new MenuActionRequest(1, 0, 1, 1, "minecraft:overworld", 0, 0, MenuAction.CLAIM, "", 0).valid());
        assertFalse(new MenuActionRequest(1, 1, 0, 1, "minecraft:overworld", 0, 0, MenuAction.CLAIM, "", 0).valid());
        assertFalse(new MenuActionRequest(1, 1, 1, 0, "minecraft:overworld", 0, 0, MenuAction.CLAIM, "", 0).valid());
    }

    @Test void boundsStringsAndDecodesUnknownActionAsInvalidInsteadOfExecutingIt() {
        assertThrows(IllegalArgumentException.class, () -> request(MenuAction.TRUST, "x".repeat(37), 7));
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), null);
        try {
            MenuActionRequest.CODEC.encode(buf, request(null, "", 0));
            assertFalse(MenuActionRequest.CODEC.decode(buf).valid());
        } finally { buf.release(); }
    }

    @Test void resultIsBoundedAndRoundTripsTheServiceOutcome() {
        var original = new MenuActionResultPayload(1, 12, 27, false, "nusacore.claim.player.not_found", List.of("River"));
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), null);
        try {
            MenuActionResultPayload.CODEC.encode(buf, original);
            assertEquals(original, MenuActionResultPayload.CODEC.decode(buf));
            assertEquals(0, buf.readableBytes());
        } finally { buf.release(); }
        assertThrows(IllegalArgumentException.class,
                () -> new MenuActionResultPayload(1, 1, 1, false, "x".repeat(129), List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new MenuActionResultPayload(1, 1, 1, false, "key", List.of("x".repeat(65))));
        assertThrows(IllegalArgumentException.class,
                () -> new MenuActionResultPayload(1, 1, 1, false, "key", List.of("1", "2", "3", "4", "5")));
    }

    @Test void incompatibleSnapshotUsesANewChannel() {
        assertEquals("nusacore:claim_menu_v3", ClaimMenuPayload.TYPE.id().toString());
        assertEquals(3, ClaimMenuProtocol.PROTOCOL_VERSION);
    }
}
