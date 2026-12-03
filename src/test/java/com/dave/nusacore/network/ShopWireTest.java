package com.dave.nusacore.network;

import com.dave.nusacore.core.shop.ShopLine;
import io.netty.buffer.Unpooled;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The staging box on the wire: a list of type-and-amount lines in both directions, and the preview that prices them.
 *
 * <p>These codecs carry no registry-backed values, so a plain buffer is enough. What matters is that a sale and its
 * preview describe the same box: a field that survived one and not the other would make the total under the box
 * disagree with what the sale pays.
 */
class ShopWireTest {
    private RegistryFriendlyByteBuf buffer() {
        return new RegistryFriendlyByteBuf(Unpooled.buffer(), null);
    }

    private static final List<ShopLine> BOX = List.of(
            new ShopLine("minecraft:wheat", 16),
            new ShopLine("minecraft:oak_log", 64));

    @Test
    void aSaleRequestRoundTripsEveryStagedLine() {
        var original = new ShopActionRequest(ShopProtocol.ACTION_VERSION, 7L, 3L, 11L, BOX);
        var buf = buffer();
        try {
            ShopActionRequest.CODEC.encode(buf, original);
            assertEquals(original, ShopActionRequest.CODEC.decode(buf));
            assertEquals(0, buf.readableBytes());
        } finally {
            buf.release();
        }
    }

    @Test
    void aSaleRequestWithNoLinesIsNotValid() {
        assertFalse(new ShopActionRequest(ShopProtocol.ACTION_VERSION, 7L, 3L, 11L, List.of()).valid());
        assertFalse(new ShopActionRequest(ShopProtocol.ACTION_VERSION - 1, 7L, 3L, 11L, BOX).valid(),
                "an older protocol is not answered as if it were current");
        assertTrue(new ShopActionRequest(ShopProtocol.ACTION_VERSION, 7L, 3L, 11L, BOX).valid());
    }

    @Test
    void thePreviewRequestCarriesTheSameBox() {
        var original = new ShopPreviewRequest(ShopProtocol.PREVIEW_VERSION, 7L, 3L, 12L, BOX);
        var buf = buffer();
        try {
            ShopPreviewRequest.CODEC.encode(buf, original);
            assertEquals(original, ShopPreviewRequest.CODEC.decode(buf));
        } finally {
            buf.release();
        }
    }

    @Test
    void thePreviewReplyKeepsEveryQuoteAndTheTotal() {
        var original = new ShopPreviewPayload(ShopProtocol.PREVIEW_VERSION, 7L, 12L, true,
                List.of(new ShopPreviewPayload.Quote("minecraft:wheat", 16, 16L, 100),
                        new ShopPreviewPayload.Quote("minecraft:oak_log", 64, 51L, 40)),
                67L);
        var buf = buffer();
        try {
            ShopPreviewPayload.CODEC.encode(buf, original);
            var decoded = ShopPreviewPayload.CODEC.decode(buf);
            assertEquals(original, decoded);
            assertTrue(decoded.isCurrentProtocol());
            assertEquals(67L, decoded.total());
        } finally {
            buf.release();
        }
    }

    @Test
    void theSnapshotCarriesTheBulkRuleTheScreenStates() {
        var original = new ShopPayload(ShopProtocol.PROTOCOL_VERSION, 7L, 3L, ShopPayload.READY, 1284L, 16, 2, 1, 1L,
                List.of(new ShopPayload.Entry("minecraft:wheat", 1L, 0, 37)), 40);
        var buf = buffer();
        try {
            ShopPayload.CODEC.encode(buf, original);
            var decoded = ShopPayload.CODEC.decode(buf);
            assertEquals(original, decoded);
            assertTrue(decoded.hasPricing());
            assertTrue(decoded.buysEverything(), "a default price means the shop buys anything");
            assertEquals(1L, decoded.defaultPrice());
            assertEquals(16, decoded.threshold());
            assertEquals(2, decoded.dropPercent());
            assertEquals(1, decoded.recoveryPercent());
        } finally {
            buf.release();
        }
    }

    @Test
    void aSnapshotWithoutPricingSaysSoRatherThanQuotingZeroes() {
        var bare = new ShopPayload(ShopProtocol.PROTOCOL_VERSION, 1L, 1L, ShopPayload.NOT_CONFIGURED, 0L, 0, 0, 0, 0L,
                List.of(), 0);
        assertFalse(bare.hasPricing());
        assertFalse(bare.buysEverything(), "no default price means only the named items are bought");
    }

    @Test
    void catalogWireCarriesRevisionSelectionAndCommittedEntries() {
        var request = new ShopAdminRequest(1, 2, 3, ShopAdminRequest.Operation.UPDATE, "minecraft:diamond", 30);
        var snapshot = new ShopAdminPayload(1, 3, 3, ShopAdminPayload.State.READY, ShopAdminPayload.Result.SAVED,
                List.of(new ShopAdminPayload.Entry("minecraft:diamond", 30, true),
                        new ShopAdminPayload.Entry("minecraft:sponge", 0, true)));
        var buf = buffer();
        try {
            ShopAdminRequest.CODEC.encode(buf, request);
            ShopAdminPayload.CODEC.encode(buf, snapshot);
            assertEquals(request, ShopAdminRequest.CODEC.decode(buf));
            assertEquals(snapshot, ShopAdminPayload.CODEC.decode(buf));
            assertEquals(0, buf.readableBytes());
            assertFalse(new ShopAdminRequest(1, 2, 3, ShopAdminRequest.Operation.UPDATE, "diamond", 30).valid());
        } finally {
            buf.release();
        }
    }
}
