package com.dave.nusacore.network;

import com.dave.nusacore.core.claim.ClaimMenuView;
import com.dave.nusacore.core.claim.LandHudView;
import com.dave.nusacore.core.claim.MenuAction;
import com.dave.nusacore.core.claim.TrustedPermission;
import com.dave.nusacore.core.currency.CurrencyHudState;
import io.netty.buffer.Unpooled;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ClaimMenuPayloadTest {
    private RegistryFriendlyByteBuf buffer() {
        // These codecs contain no registry-backed values.
        return new RegistryFriendlyByteBuf(Unpooled.buffer(), null);
    }

    private ClaimMenuView view(ClaimMenuView.Status status) {
        return new ClaimMenuView(status, "owner", -12, -1, 1_700_000_000L, null,
                java.util.List.of(new ClaimMenuView.TrustedEntry("River",
                        java.util.Set.of(TrustedPermission.BUILD, TrustedPermission.USE), true, java.util.UUID.randomUUID())),
                java.util.Set.of(TrustedPermission.USE), 1, status == ClaimMenuView.Status.OWN,
                java.util.Set.of(MenuAction.TRUST, MenuAction.UNCLAIM), "");
    }

    @Test void roundTripsAllStatusesAndNegativeChunkCoordinates() {
        for (var status : ClaimMenuView.Status.values()) {
            var original = new ClaimMenuPayload(ClaimMenuProtocol.PROTOCOL_VERSION, 17, true, "minecraft:the_nether",
                    -12, -1, view(status), 1);
            var buf = buffer();
            try {
                ClaimMenuPayload.CODEC.encode(buf, original);
                assertTrue(buf.readableBytes() < 400);
                assertEquals(original, ClaimMenuPayload.CODEC.decode(buf));
                assertEquals(0, buf.readableBytes());
            } finally { buf.release(); }
        }
    }
    @Test void roundTripsExpiryPresentAndAbsent() {
        var withExpiry = new ClaimMenuView(ClaimMenuView.Status.OWN, "o", 0, 0, 1L, 2L, java.util.List.of(),
                java.util.Set.of(), 0, true, java.util.Set.of(MenuAction.UNCLAIM), "");
        var buf = buffer();
        try {
            var payload = new ClaimMenuPayload(ClaimMenuProtocol.PROTOCOL_VERSION, 1, true, "minecraft:overworld",
                    0, 0, withExpiry, 2);
            ClaimMenuPayload.CODEC.encode(buf, payload);
            assertEquals(2L, ClaimMenuPayload.CODEC.decode(buf).view().expiresAtEpochSecond());
        } finally { buf.release(); }
        var absent = buffer();
        try {
            var payload = new ClaimMenuPayload(ClaimMenuProtocol.PROTOCOL_VERSION, 1, true, "minecraft:overworld",
                    0, 0, new ClaimMenuView(ClaimMenuView.Status.OWN, "o", 0, 0, 1L, null, java.util.List.of(),
                            java.util.Set.of(), 0, true, java.util.Set.of(MenuAction.UNCLAIM), ""), 3);
            ClaimMenuPayload.CODEC.encode(absent, payload);
            assertNull(ClaimMenuPayload.CODEC.decode(absent).view().expiresAtEpochSecond());
        } finally { absent.release(); }
    }
    @Test void roundTripKeepsProtocolVersionAndDetectsMismatch() {
        var original = new ClaimMenuPayload(999, 3, true, "minecraft:overworld", -12, -1,
                view(ClaimMenuView.Status.OWN), 1);
        var buf = buffer();
        try {
            ClaimMenuPayload.CODEC.encode(buf, original);
            var decoded = ClaimMenuPayload.CODEC.decode(buf);
            assertEquals(999, decoded.protocolVersion());
            assertFalse(decoded.isCurrentProtocol(), "a foreign protocol version must be detectable, not accepted");
            assertTrue(new ClaimMenuPayload(ClaimMenuProtocol.PROTOCOL_VERSION, 3, true, "minecraft:overworld", -12, -1,
                    view(ClaimMenuView.Status.OWN), 1).isCurrentProtocol());
        } finally { buf.release(); }
    }
    @Test void rejectsOversizedFields() {
        assertThrows(IllegalArgumentException.class, () -> new ClaimMenuPayload(ClaimMenuProtocol.PROTOCOL_VERSION, 1,
                false, "x".repeat(257), 0, 0, ClaimMenuView.unknown(0, 0), 1));
        assertThrows(IllegalArgumentException.class, () -> new ClaimMenuPayload(ClaimMenuProtocol.PROTOCOL_VERSION, 1,
                false, "minecraft:overworld", 0, 0, new ClaimMenuView(ClaimMenuView.Status.OWN, "x".repeat(65),
                        0, 0, 0L, null, java.util.List.of(), java.util.Set.of(), 0, true, java.util.Set.of(), ""), 1));
    }
    @Test void rejectsEnvelopeThatDisagreesWithItsView() {
        assertThrows(IllegalArgumentException.class, () -> new ClaimMenuPayload(ClaimMenuProtocol.PROTOCOL_VERSION, 1,
                false, "minecraft:overworld", 5, 5, ClaimMenuView.unknown(0, 0), 1));
    }
    @Test void rejectsInvalidStateOnWire() {
        var buf = buffer();
        try {
            buf.writeVarInt(ClaimMenuProtocol.PROTOCOL_VERSION);
            buf.writeLong(1);
            buf.writeBoolean(true);
            buf.writeUtf("minecraft:overworld", 256);
            buf.writeInt(0);
            buf.writeInt(0);
            buf.writeByte(255);
            buf.writeUtf("", 64);
            assertThrows(IllegalArgumentException.class, () -> ClaimMenuPayload.CODEC.decode(buf));
        } finally { buf.release(); }
    }
    @Test void rejectsTooManyTrustedEntriesOnWire() {
        var buf = buffer();
        try {
            buf.writeVarInt(ClaimMenuProtocol.PROTOCOL_VERSION);
            buf.writeLong(1);
            buf.writeBoolean(true);
            buf.writeUtf("minecraft:overworld", 256);
            buf.writeInt(0);
            buf.writeInt(0);
            buf.writeByte(ClaimMenuView.Status.OWN.ordinal());
            buf.writeUtf("", 64);
            buf.writeVarInt(0);
            buf.writeBoolean(true);
            buf.writeByte(0);
            buf.writeLong(0L);
            buf.writeLong(0L);
            buf.writeByte(ClaimMenuPayload.MAX_TRUSTED + 1);
            assertThrows(IllegalArgumentException.class, () -> ClaimMenuPayload.CODEC.decode(buf));
        } finally { buf.release(); }
    }
    @Test void hudPayloadRoundTripsAndRejectsBadDetail() {
        var buf = buffer();
        try {
            var original = new ClaimHudPayload(ClaimMenuProtocol.SIDEBAR_PROTOCOL_VERSION, "minecraft:overworld", 4, -9,
                    ClaimMenuView.Status.OTHER, "akses: build", 0, CurrencyHudState.READY, Long.MAX_VALUE);
            ClaimHudPayload.CODEC.encode(buf, original);
            assertTrue(buf.readableBytes() < 200);
            assertEquals(original, ClaimHudPayload.CODEC.decode(buf));
            assertEquals(0, buf.readableBytes());
        } finally { buf.release(); }
        assertThrows(IllegalArgumentException.class, () -> new ClaimHudPayload(ClaimMenuProtocol.SIDEBAR_PROTOCOL_VERSION,
                "minecraft:overworld", 0, 0, ClaimMenuView.Status.OWN,
                "x".repeat(LandHudView.Chip.MAX_DETAIL + 1), 0, CurrencyHudState.HIDDEN, 0));
    }
    @Test void hudPayloadCarriesNoLocationItCouldActOn() {
        // bounded and read-only: the only positional fields are the chunk being described
        var payload = new ClaimHudPayload(ClaimMenuProtocol.SIDEBAR_PROTOCOL_VERSION, "minecraft:overworld", 4, -9,
                ClaimMenuView.Status.WILDERNESS, "tidak diklaim", 0, CurrencyHudState.HIDDEN, 0);
        assertEquals(4, payload.chunkX());
        assertEquals(-9, payload.chunkZ());
    }

    @Test void currencyStateIsBoundedAndOnlyReadyCarriesBalance() {
        int readyBytes = -1;
        int nonReadyBytes = -1;
        for (var state : CurrencyHudState.values()) {
            long balance = state == CurrencyHudState.READY ? Long.MAX_VALUE : 0L;
            var payload = new ClaimHudPayload(ClaimMenuProtocol.SIDEBAR_PROTOCOL_VERSION, "minecraft:overworld", 0, 0,
                    ClaimMenuView.Status.UNKNOWN, "", 0, state, balance);
            var buf = buffer();
            try {
                ClaimHudPayload.CODEC.encode(buf, payload);
                if (state == CurrencyHudState.READY) readyBytes = buf.readableBytes();
                else {
                    if (nonReadyBytes < 0) nonReadyBytes = buf.readableBytes();
                    assertEquals(nonReadyBytes, buf.readableBytes(), "non-ready states omit the balance long");
                }
                assertEquals(payload, ClaimHudPayload.CODEC.decode(buf));
                assertEquals(0, buf.readableBytes());
            } finally { buf.release(); }
        }
        assertEquals(nonReadyBytes + 8, readyBytes, "only READY carries the balance long");
        assertThrows(IllegalArgumentException.class, () -> new ClaimHudPayload(
                ClaimMenuProtocol.SIDEBAR_PROTOCOL_VERSION, "minecraft:overworld", 0, 0,
                ClaimMenuView.Status.UNKNOWN, "", 0, CurrencyHudState.LOADING, 1));
        assertThrows(IllegalArgumentException.class, () -> new ClaimHudPayload(
                ClaimMenuProtocol.SIDEBAR_PROTOCOL_VERSION, "minecraft:overworld", 0, 0,
                ClaimMenuView.Status.UNKNOWN, "", 0, CurrencyHudState.READY, -1));
        assertEquals(CurrencyHudState.HIDDEN, ClaimHudPayload.cleared().currencyState());
        assertTrue(ClaimHudPayload.cleared().isCleared());
        var clearBuf = buffer();
        try {
            ClaimHudPayload.CODEC.encode(clearBuf, ClaimHudPayload.cleared());
            var clear = ClaimHudPayload.CODEC.decode(clearBuf);
            assertTrue(clear.isCleared());
            assertEquals("", clear.dimension());
            assertEquals(0, clear.ownedClaimCount());
            assertEquals(CurrencyHudState.HIDDEN, clear.currencyState());
            assertEquals(0L, clear.scripBalance());
            assertEquals(0, clearBuf.readableBytes());
        } finally { clearBuf.release(); }
    }

    @Test void rejectsInvalidCurrencyStateOnWire() {
        var buf = buffer();
        try {
            buf.writeVarInt(ClaimMenuProtocol.SIDEBAR_PROTOCOL_VERSION);
            buf.writeUtf("minecraft:overworld", 256);
            buf.writeInt(0);
            buf.writeInt(0);
            buf.writeByte(ClaimMenuView.Status.UNKNOWN.ordinal());
            buf.writeUtf("", LandHudView.Chip.MAX_DETAIL);
            buf.writeVarInt(0);
            buf.writeByte(255);
            assertThrows(IllegalArgumentException.class, () -> ClaimHudPayload.CODEC.decode(buf));
        } finally { buf.release(); }
    }
    @Test void closeRequestIsFixedSize() {
        var buf = buffer();
        try {
            CloseClaimMenuPayload.CODEC.encode(buf, new CloseClaimMenuPayload(42));
            assertEquals(8, buf.readableBytes());
            assertEquals(42, CloseClaimMenuPayload.CODEC.decode(buf).menuId());
        } finally { buf.release(); }
    }
}
