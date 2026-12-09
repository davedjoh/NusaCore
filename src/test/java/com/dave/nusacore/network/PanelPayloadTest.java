package com.dave.nusacore.network;

import com.dave.nusacore.core.panel.PanelAction;
import com.dave.nusacore.core.panel.PanelPage;
import com.dave.nusacore.core.panel.PickerEntry;

import io.netty.buffer.Unpooled;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The /menu panel channel on the wire, and the two rules that keep it honest.
 *
 * <p>First: only the section the page names travels, so a guild page cannot ship quest rows or a tax page a member
 * list. Second: a page row can never display more progress than its target, because the payload refuses to be
 * constructed that way.
 */
class PanelPayloadTest {
    private RegistryFriendlyByteBuf buffer() {
        return new RegistryFriendlyByteBuf(Unpooled.buffer(), null);
    }

    private static PanelPayload.Guild joined() {
        return new PanelPayload.Guild("Nusa", "Basis di lembah utara.", 4, 10, PanelPayload.Guild.ROLE_OWNER,
                1_700_000_000L,
                List.of(new PanelPayload.Member("Dave", true, UUID.randomUUID(), PanelPayload.Guild.ROLE_OWNER),
                        new PanelPayload.Member("Budi", false, UUID.randomUUID(), PanelPayload.Guild.ROLE_MEMBER)),
                List.of("Kawan"), List.of(new PanelPayload.Summary("Nusa", 4)), 500L, true, 100L, 100L, 1284L);
    }

    @Test
    void aGuildPageRoundTripsItsSectionAndLeavesTheOthersEmpty() {
        var original = new PanelPayload(PanelProtocol.PROTOCOL_VERSION, 7L, 3L, (byte) PanelPage.GUILD.ordinal(),
                PanelPayload.READY, joined(), PanelPayload.Quest.empty(), PanelPayload.Tax.empty(),
                PanelPayload.Claims.empty());
        var buf = buffer();
        try {
            PanelPayload.CODEC.encode(buf, original);
            var decoded = PanelPayload.CODEC.decode(buf);
            assertEquals(original, decoded);
            assertEquals(PanelPage.GUILD, decoded.pageKind());
            assertEquals("Nusa", decoded.guild().name());
            assertEquals(2, decoded.guild().members().size());
            assertTrue(decoded.quest().daily().isEmpty() && decoded.quest().player().isEmpty(),
                    "a guild page carries no quest rows");
            assertEquals(0, buf.readableBytes());
        } finally {
            buf.release();
        }
    }

    @Test
    void aFreeButConfiguredGuildStillOffersCreation() {
        // "Not configured" and "configured at zero" are different states: the first hides the button, the second must
        // not, or a server that made guilds free would have no way to create one from the menu.
        var free = new PanelPayload.Guild("", "", 0, 20, PanelPayload.Guild.ROLE_MEMBER, 0L, List.of(), List.of(),
                List.of(), 0L, true, 0L, 0L, 0L);
        var original = new PanelPayload(PanelProtocol.PROTOCOL_VERSION, 7L, 8L, (byte) PanelPage.GUILD.ordinal(),
                PanelPayload.READY, free, PanelPayload.Quest.empty(), PanelPayload.Tax.empty(),
                PanelPayload.Claims.empty());
        var buf = buffer();
        try {
            PanelPayload.CODEC.encode(buf, original);
            var decoded = PanelPayload.CODEC.decode(buf);
            assertTrue(decoded.guild().createEnabled());
            assertEquals(0L, decoded.guild().createPrice());
        } finally {
            buf.release();
        }
        var unconfigured = new PanelPayload.Guild("", "", 0, 0, PanelPayload.Guild.ROLE_MEMBER, 0L, List.of(),
                List.of(), List.of(), 0L, false, 0L, 0L, 0L);
        assertFalse(unconfigured.createEnabled());
    }

    @Test
    void aContractPageRoundTripsTheThreeListsAndRefusesTooManyRows() {
        var row = new PanelPayload.Contract("Escort the cart", "Hancurkan batu", 4, 2, 200, "Budi", false);
        var contracts = new PanelPayload.Contracts(340L, true, true, true, true, List.of(row), List.of(row),
                List.of());
        var original = new PanelPayload(PanelProtocol.PROTOCOL_VERSION, 7L, 10L,
                (byte) PanelPage.CONTRACTS.ordinal(), PanelPayload.READY, PanelPayload.Guild.empty(),
                PanelPayload.Quest.empty(), PanelPayload.Tax.empty(), PanelPayload.Claims.empty(),
                PanelPayload.Profile.empty(), contracts, List.of());
        var buf = buffer();
        try {
            PanelPayload.CODEC.encode(buf, original);
            var decoded = PanelPayload.CODEC.decode(buf);
            assertEquals(original, decoded);
            assertEquals(50, decoded.contracts().open().get(0).percent());
            assertEquals(200L, decoded.contracts().taken().get(0).escrow());
            assertTrue(decoded.contracts().canPublish());
            assertEquals(0, buf.readableBytes());
        } finally {
            buf.release();
        }
        List<PanelPayload.Contract> tooMany = java.util.stream.IntStream.range(0, PanelPayload.MAX_CONTRACTS + 1)
                .mapToObj(index -> new PanelPayload.Contract("Contract " + index, "", 1, 0, 10, "", false))
                .toList();
        assertThrows(IllegalArgumentException.class, () -> new PanelPayload.Contracts(0L, false, false, false,
                false, tooMany, List.of(), List.of()), "the page carries at most eight open contracts");
        assertThrows(IllegalArgumentException.class,
                () -> new PanelPayload.Contract("x", "", 1, 2, 10, "", false), "progress may not pass its target");
    }

    @Test
    void aQuestPageRoundTripsProgressAndRefusesToOverfill() {
        var row = new PanelPayload.Row("Panen pertama", (byte) 0, (byte) 0, 16, 12, "+50 Scrip", false, false,
                "Panen blok apa saja");
        var original = new PanelPayload(PanelProtocol.PROTOCOL_VERSION, 7L, 4L, (byte) PanelPage.QUEST.ordinal(),
                PanelPayload.READY, PanelPayload.Guild.empty(), new PanelPayload.Quest(25L, List.of(row), List.of()),
                PanelPayload.Tax.empty(), PanelPayload.Claims.empty());
        var buf = buffer();
        try {
            PanelPayload.CODEC.encode(buf, original);
            var decoded = PanelPayload.CODEC.decode(buf);
            assertEquals(original, decoded);
            assertEquals(75, decoded.quest().daily().get(0).percent());
        } finally {
            buf.release();
        }
        assertThrows(IllegalArgumentException.class,
                () -> new PanelPayload.Row("x", (byte) 0, (byte) 0, 5, 7, "", false, false),
                "a row may never read 7/5");
    }

    @Test
    void aTaxPageRoundTripsItsInvoices() {
        var invoice = new PanelPayload.Invoice((byte) 0, "Pajak aset · klaim 12,-4", 180L, 1_700_000_000L, true);
        var original = new PanelPayload(PanelProtocol.PROTOCOL_VERSION, 7L, 5L, (byte) PanelPage.TAX.ordinal(),
                PanelPayload.READY, PanelPayload.Guild.empty(), PanelPayload.Quest.empty(),
                new PanelPayload.Tax(240L, true, 1, List.of(invoice)), PanelPayload.Claims.empty());
        var buf = buffer();
        try {
            PanelPayload.CODEC.encode(buf, original);
            assertEquals(original, PanelPayload.CODEC.decode(buf));
        } finally {
            buf.release();
        }
    }

    @Test
    void aClaimsPageRoundTripsTheAllowanceAndTheRows() {
        var claim = new PanelPayload.Claim("minecraft:overworld", 192, -64, 207, -49, 3, 240L, true);
        var original = new PanelPayload(PanelProtocol.PROTOCOL_VERSION, 7L, 6L, (byte) PanelPage.CLAIMS.ordinal(),
                PanelPayload.READY, PanelPayload.Guild.empty(), PanelPayload.Quest.empty(), PanelPayload.Tax.empty(),
                new PanelPayload.Claims(256, 256L, 5L, true, 240L, false, 1, List.of(claim)));
        var buf = buffer();
        try {
            PanelPayload.CODEC.encode(buf, original);
            var decoded = PanelPayload.CODEC.decode(buf);
            assertEquals(original, decoded);
            assertEquals(256, decoded.claims().freeBlocks());
            assertEquals(256L, decoded.claims().usedBlocks());
            assertEquals(16, decoded.claims().rows().get(0).width());
            assertTrue(decoded.claims().rows().get(0).suspended());
        } finally {
            buf.release();
        }
    }

    @Test
    void aProfilePageRoundTripsItsIdentityAndPayees() {
        var profile = new PanelPayload.Profile("Dave", "NUSA-AAAA-BBBB", "Nusa", 1_284L, 256L, 400, true,
                List.of(new PanelPayload.Payee("Budi", "NUSA-CCCC-DDDD", "Nusa", UUID.randomUUID()),
                        new PanelPayload.Payee("Sari", "", "", UUID.randomUUID())));
        var original = new PanelPayload(PanelProtocol.PROTOCOL_VERSION, 7L, 9L, (byte) PanelPage.PROFILE.ordinal(),
                PanelPayload.READY, PanelPayload.Guild.empty(), PanelPayload.Quest.empty(), PanelPayload.Tax.empty(),
                PanelPayload.Claims.empty(), profile);
        var buf = buffer();
        try {
            PanelPayload.CODEC.encode(buf, original);
            var decoded = PanelPayload.CODEC.decode(buf);
            assertEquals(original, decoded);
            assertEquals(2, decoded.profile().players().size());
            assertTrue(decoded.profile().payEnabled());
            assertEquals("NUSA-CCCC-DDDD", decoded.profile().players().get(0).nusaId());
            assertEquals(0, buf.readableBytes());
        } finally {
            buf.release();
        }
        assertThrows(IllegalArgumentException.class, () -> new PanelPayload.Profile("Dave", "", "", 0L, 0L, 0,
                true, List.of(
                        new PanelPayload.Payee("A", "", "", UUID.randomUUID()),
                        new PanelPayload.Payee("B", "", "", UUID.randomUUID()),
                        new PanelPayload.Payee("C", "", "", UUID.randomUUID()),
                        new PanelPayload.Payee("D", "", "", UUID.randomUUID()),
                        new PanelPayload.Payee("E", "", "", UUID.randomUUID()))),
                "the page carries at most four payees");
    }

    @Test
    void aRequestNamesOnePageInTheBookTheServerOpened() {
        var request = new PanelRequest(PanelProtocol.PROTOCOL_VERSION, 9L, (byte) PanelPage.CLAIMS.ordinal());
        var buf = buffer();
        try {
            PanelRequest.CODEC.encode(buf, request);
            assertEquals(request, PanelRequest.CODEC.decode(buf));
            assertEquals(0, buf.readableBytes());
        } finally {
            buf.release();
        }
        assertThrows(IllegalArgumentException.class,
                () -> new PanelRequest(PanelProtocol.PROTOCOL_VERSION, 0L, (byte) PanelPage.CLAIMS.ordinal()));
    }

    @Test
    void anActionValidatesItsTargetByWhatItNeeds() {
        var invite = new PanelActionRequest(PanelProtocol.ACTION_VERSION, 9L, 4L, 1L,
                (byte) PanelAction.GUILD_INVITE.ordinal(), "Budi");
        assertTrue(invite.valid());
        assertEquals(PanelAction.GUILD_INVITE, invite.actionKind());
        assertFalse(new PanelActionRequest(PanelProtocol.ACTION_VERSION, 9L, 4L, 1L,
                (byte) PanelAction.GUILD_INVITE.ordinal(), "not a name!").valid());
        assertFalse(new PanelActionRequest(PanelProtocol.ACTION_VERSION, 9L, 4L, 1L,
                (byte) PanelAction.GUILD_RENAME.ordinal(), "   ").valid(), "a rename needs text");
        assertTrue(new PanelActionRequest(PanelProtocol.ACTION_VERSION, 9L, 4L, 1L,
                (byte) PanelAction.GUILD_LEAVE.ordinal(), "").valid(), "leave needs no target");
        assertTrue(new PanelActionRequest(PanelProtocol.ACTION_VERSION, 9L, 4L, 1L,
                (byte) PanelAction.PAY_SEND.ordinal(), "Budi|" + UUID.randomUUID() + "|40").valid());
        assertFalse(new PanelActionRequest(PanelProtocol.ACTION_VERSION, 9L, 4L, 1L,
                (byte) PanelAction.PAY_SEND.ordinal(), "   ").valid(), "a payment needs an amount");
    }

    @Test
    void everyPageIsEitherAClaimPageOrAPanelPage() {
        assertFalse(PanelPage.LAND.isPanel());
        assertFalse(PanelPage.ACCESS.isPanel());
        assertTrue(PanelPage.CLAIMS.isPanel());
        assertTrue(PanelPage.GUILD.isPanel());
        assertTrue(PanelPage.QUEST.isPanel());
        assertTrue(PanelPage.TAX.isPanel());
        assertTrue(PanelPage.PROFILE.isPanel());
        assertTrue(PanelPage.CONTRACTS.isPanel());
        for (PanelPage page : PanelPage.values()) {
            assertEquals(page, PanelPage.of(page.ordinal()));
        }
        assertThrows(IllegalArgumentException.class, () -> PanelPage.of(-1));
        assertThrows(IllegalArgumentException.class, () -> PanelPage.of(PanelPage.values().length));
    }

    private static PickerEntry person(String name, boolean online) {
        return new PickerEntry(name, "NUSA-AAAA-BBBB", UUID.randomUUID(), online);
    }

    @Test
    void thePlayerListRidesOnAnyPage() {
        for (PanelPage page : List.of(PanelPage.GUILD, PanelPage.CLAIMS, PanelPage.PROFILE)) {
            var original = new PanelPayload(PanelProtocol.PROTOCOL_VERSION, 7L, 12L, (byte) page.ordinal(),
                    PanelPayload.READY, PanelPayload.Guild.empty(), PanelPayload.Quest.empty(),
                    PanelPayload.Tax.empty(), PanelPayload.Claims.empty(), PanelPayload.Profile.empty(),
                    List.of(person("Budi", true), person("Sari", false)));
            var buf = buffer();
            try {
                PanelPayload.CODEC.encode(buf, original);
                var decoded = PanelPayload.CODEC.decode(buf);
                assertEquals(original, decoded, "page " + page);
                assertEquals(List.of("Budi", "Sari"),
                        decoded.people().stream().map(com.dave.nusacore.core.panel.PickerEntry::name).toList());
                assertTrue(decoded.people().get(0).online());
                assertFalse(decoded.people().get(1).online());
                assertEquals(0, buf.readableBytes());
            } finally {
                buf.release();
            }
        }
    }

    @Test
    void aPageWithoutAPlayerListSaysSoRatherThanGuessing() {
        var original = new PanelPayload(PanelProtocol.PROTOCOL_VERSION, 7L, 13L, (byte) PanelPage.TAX.ordinal(),
                PanelPayload.READY, PanelPayload.Guild.empty(), PanelPayload.Quest.empty(), PanelPayload.Tax.empty(),
                PanelPayload.Claims.empty());

        assertTrue(original.people().isEmpty());
    }

    @Test
    void aPlayerListBeyondThePacketBudgetIsRefused() {
        List<com.dave.nusacore.core.panel.PickerEntry> tooMany = java.util.stream.IntStream
                .range(0, PanelPayload.MAX_PEOPLE + 1)
                .mapToObj(index -> person("Player" + index, true))
                .toList();

        assertThrows(IllegalArgumentException.class,
                () -> new PanelPayload(PanelProtocol.PROTOCOL_VERSION, 7L, 14L, (byte) PanelPage.GUILD.ordinal(),
                        PanelPayload.READY, PanelPayload.Guild.empty(), PanelPayload.Quest.empty(),
                        PanelPayload.Tax.empty(), PanelPayload.Claims.empty(), PanelPayload.Profile.empty(),
                        tooMany));
    }
}
