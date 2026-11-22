package com.dave.nusacore.core.guild;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The guild rules, exercised as pure functions with no database and no game.
 *
 * <p>Each case states which decision-log rule it is protecting: one guild per player (GQ-018), owner-only management
 * (GQ-012, GQ-021), the recorded purchase price (GQ-025), a refund below the price (GQ-014), and the server's member
 * cap (GQ-024).
 */
class GuildRulesTest {
    private static final UUID OWNER = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID MEMBER = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID OTHER = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID GUILD_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID OPERATION = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final Instant NOW = Instant.parse("2026-05-06T07:08:09Z");

    private static final GuildConfig CONFIG = new GuildConfig(
            OptionalLong.of(500), OptionalLong.of(100), OptionalLong.of(50), OptionalInt.of(50), OptionalInt.of(4));

    // ---------------------------------------------------------------------------------------------------------
    // Names
    // ---------------------------------------------------------------------------------------------------------

    @Test
    void namesAreBoundedAndCaseInsensitive() {
        assertEquals("Nusa", GuildNames.normalise("  Nusa  ").orElseThrow());
        assertEquals(Optional.empty(), GuildNames.normalise("ab"));
        assertEquals(Optional.empty(), GuildNames.normalise("a".repeat(GuildNames.MAX_LENGTH + 1)));
        assertEquals("a".repeat(GuildNames.MAX_LENGTH), GuildNames.normalise("a".repeat(GuildNames.MAX_LENGTH))
                .orElseThrow());
        assertEquals(Optional.empty(), GuildNames.normalise("has space"));
        assertEquals(Optional.empty(), GuildNames.normalise("has-dash"));
        assertEquals(Optional.empty(), GuildNames.normalise(null));
        assertEquals(GuildNames.key("NUSA"), GuildNames.key("nusa"));
    }

    @Test
    void descriptionsRejectControlCharactersAndOverlongText() {
        assertEquals("About us", GuildNames.normaliseDescription("  About us  ").orElseThrow());
        assertEquals(Optional.empty(), GuildNames.normaliseDescription("two\nlines"));
        assertEquals(Optional.empty(), GuildNames.normaliseDescription("x".repeat(
                GuildNames.MAX_DESCRIPTION_LENGTH + 1)));
        assertEquals("", GuildNames.normaliseDescription("   ").orElseThrow());
    }

    // ---------------------------------------------------------------------------------------------------------
    // Create (GQ-018, GQ-025)
    // ---------------------------------------------------------------------------------------------------------

    @Test
    void creationNeedsAPriceAndACapAndRefusesToInventOne() {
        GuildRules.Decision decision = GuildRules.decide(
                new GuildRequest.Create(OWNER, "Nusa", GUILD_ID, OPERATION),
                GuildState.empty(), GuildConfig.unconfigured(), NOW);

        assertFalse(decision.allowed());
        assertEquals(GuildResult.Status.NOT_CONFIGURED, decision.result().status());
        assertEquals("creationPrice", decision.result().detail());
    }

    @Test
    void creationRecordsTheChargedPriceAndTheOperationThatPaidIt() {
        GuildRules.Decision decision = GuildRules.decide(
                new GuildRequest.Create(OWNER, "  Nusa  ", GUILD_ID, OPERATION),
                GuildState.empty(), CONFIG, NOW);

        assertTrue(decision.allowed());
        assertEquals(GuildResult.Status.CREATED, decision.result().status());
        assertEquals(500, decision.amount());
        Guild guild = decision.guild();
        assertEquals("Nusa", guild.name());
        assertEquals(GuildNames.key("Nusa"), guild.nameKey());
        assertEquals(OWNER, guild.ownerId());
        assertEquals(1, guild.memberCount());
        assertEquals(500, guild.purchasePrice(), "the charged price is recorded for the refund");
        assertEquals(OPERATION, guild.purchaseOperationId());
        assertEquals("", guild.description());
    }

    @Test
    void oneGuildPerPlayerIsEnforcedOnCreateAndOnAccept() {
        GuildState state = stateWith(guild("Nusa", OWNER, Map.of()));

        GuildRules.Decision create = GuildRules.decide(
                new GuildRequest.Create(OWNER, "Second", UUID.randomUUID(), OPERATION), state, CONFIG, NOW);
        assertEquals(GuildResult.Status.ALREADY_IN_GUILD, create.result().status());

        GuildState invited = state.withInvite(GUILD_ID, OWNER);
        GuildRules.Decision accept = GuildRules.decide(
                new GuildRequest.Accept(OWNER, GUILD_ID), invited, CONFIG, NOW);
        assertEquals(GuildResult.Status.ALREADY_IN_GUILD, accept.result().status());
    }

    @Test
    void duplicateNamesAreRefusedCaseInsensitively() {
        GuildState state = stateWith(guild("Nusa", OTHER, Map.of()));
        GuildRules.Decision decision = GuildRules.decide(
                new GuildRequest.Create(OWNER, "nUsA", UUID.randomUUID(), OPERATION), state, CONFIG, NOW);
        assertEquals(GuildResult.Status.NAME_TAKEN, decision.result().status());
    }

    // ---------------------------------------------------------------------------------------------------------
    // Rename and describe (GQ-012, GQ-013)
    // ---------------------------------------------------------------------------------------------------------

    @Test
    void onlyTheOwnerMayRenameOrDescribeAndEachChangeHasItsOwnPrice() {
        Guild guild = guild("Nusa", OWNER, Map.of(MEMBER, GuildRole.MEMBER));
        GuildState state = stateWith(guild);

        assertEquals(GuildResult.Status.NOT_OWNER, GuildRules.decide(
                new GuildRequest.Rename(MEMBER, "Other", OPERATION), state, CONFIG, NOW).result().status());
        assertEquals(GuildResult.Status.NOT_OWNER, GuildRules.decide(
                new GuildRequest.Describe(MEMBER, "text", OPERATION), state, CONFIG, NOW).result().status());

        GuildRules.Decision rename = GuildRules.decide(
                new GuildRequest.Rename(OWNER, "Renamed", OPERATION), state, CONFIG, NOW);
        assertTrue(rename.allowed());
        assertEquals(100, rename.amount());
        assertEquals("Renamed", rename.guild().name());

        GuildRules.Decision describe = GuildRules.decide(
                new GuildRequest.Describe(OWNER, "We build together", OPERATION), state, CONFIG, NOW);
        assertTrue(describe.allowed());
        assertEquals(50, describe.amount());
        assertEquals("We build together", describe.guild().description());
    }

    @Test
    void anUnchangedNameOrDescriptionIsRefusedBeforeAnyCharge() {
        Guild guild = guild("Nusa", OWNER, Map.of()).withDescription("same");
        GuildState state = stateWith(guild);

        assertEquals(GuildResult.Status.NAME_UNCHANGED, GuildRules.decide(
                new GuildRequest.Rename(OWNER, "nusa", OPERATION), state, CONFIG, NOW).result().status());
        assertEquals(GuildResult.Status.DESCRIPTION_UNCHANGED, GuildRules.decide(
                new GuildRequest.Describe(OWNER, " same ", OPERATION), state, CONFIG, NOW).result().status());
    }

    @Test
    void renameAndDescribeRefuseWhenTheirPriceIsNotConfigured() {
        GuildConfig partial = new GuildConfig(OptionalLong.of(500), OptionalLong.empty(), OptionalLong.empty(),
                OptionalInt.of(50), OptionalInt.of(4));
        GuildState state = stateWith(guild("Nusa", OWNER, Map.of()));

        assertEquals(GuildResult.Status.NOT_CONFIGURED, GuildRules.decide(
                new GuildRequest.Rename(OWNER, "Renamed", OPERATION), state, partial, NOW).result().status());
        assertEquals(GuildResult.Status.NOT_CONFIGURED, GuildRules.decide(
                new GuildRequest.Describe(OWNER, "text", OPERATION), state, partial, NOW).result().status());
    }

    // ---------------------------------------------------------------------------------------------------------
    // Disband (GQ-014, GQ-025)
    // ---------------------------------------------------------------------------------------------------------

    @Test
    void disbandRefundsTheConfiguredShareOfTheRecordedPriceNotTheConfiguredPriceOfTheDay() {
        Guild bought = guild("Nusa", OWNER, Map.of(MEMBER, GuildRole.MEMBER));

        // The refund follows the guild's own 500, even though a later config could say something else.
        GuildConfig cheaperNow = new GuildConfig(OptionalLong.of(50), OptionalLong.of(100), OptionalLong.of(50),
                OptionalInt.of(50), OptionalInt.of(4));
        GuildRules.Decision decision = GuildRules.decide(
                new GuildRequest.Disband(OWNER, OPERATION), stateWith(bought), cheaperNow, NOW);

        assertTrue(decision.allowed());
        assertEquals(GuildResult.Status.DISBANDED, decision.result().status());
        assertEquals(250, decision.amount());
    }

    @Test
    void onlyTheOwnerMayDisbandAndOnlyWhenARefundShareIsConfigured() {
        GuildState state = stateWith(guild("Nusa", OWNER, Map.of(MEMBER, GuildRole.MEMBER)));
        assertEquals(GuildResult.Status.NOT_OWNER, GuildRules.decide(
                new GuildRequest.Disband(MEMBER, OPERATION), state, CONFIG, NOW).result().status());

        GuildConfig noRefund = new GuildConfig(OptionalLong.of(500), OptionalLong.of(100), OptionalLong.of(50),
                OptionalInt.empty(), OptionalInt.of(4));
        assertEquals(GuildResult.Status.NOT_CONFIGURED, GuildRules.decide(
                new GuildRequest.Disband(OWNER, OPERATION), state, noRefund, NOW).result().status());
    }

    @Test
    void refundRoundsDownSoItCanNeverReachThePrice() {
        assertEquals(0, CONFIG.refundFor(1));
        assertEquals(249, CONFIG.refundFor(499));
        assertEquals(249, CONFIG.refundFor(500) - 1);
        assertEquals(0, new GuildConfig(OptionalLong.of(500), OptionalLong.empty(), OptionalLong.empty(),
                OptionalInt.of(0), OptionalInt.of(4)).refundFor(500));
    }

    // ---------------------------------------------------------------------------------------------------------
    // Membership (GQ-019, GQ-021, GQ-022, GQ-023, GQ-024)
    // ---------------------------------------------------------------------------------------------------------

    @Test
    void inviteNeedsAGuildANonMemberTargetAndRoomInTheGuild() {
        GuildState empty = GuildState.empty();
        assertEquals(GuildResult.Status.NO_GUILD, GuildRules.decide(
                new GuildRequest.Invite(OWNER, OTHER), empty, CONFIG, NOW).result().status());

        GuildState state = stateWith(guild("Nusa", OWNER, Map.of(MEMBER, GuildRole.MEMBER)));
        assertEquals(GuildResult.Status.INVITE_SELF, GuildRules.decide(
                new GuildRequest.Invite(OWNER, OWNER), state, CONFIG, NOW).result().status());
        assertEquals(GuildResult.Status.TARGET_IN_GUILD, GuildRules.decide(
                new GuildRequest.Invite(OWNER, MEMBER), state, CONFIG, NOW).result().status());

        GuildRules.Decision invited = GuildRules.decide(
                new GuildRequest.Invite(OWNER, OTHER), state, CONFIG, NOW);
        assertTrue(invited.allowed());
        assertEquals(GuildResult.Status.INVITED, invited.result().status());
    }

    @Test
    void aFullGuildRefusesInvitesAndAccepts() {
        GuildConfig tiny = new GuildConfig(OptionalLong.of(500), OptionalLong.of(100), OptionalLong.of(50),
                OptionalInt.of(50), OptionalInt.of(2));
        GuildState state = stateWith(guild("Nusa", OWNER, Map.of(MEMBER, GuildRole.MEMBER))).withInvite(GUILD_ID, OTHER);

        GuildRules.Decision invite = GuildRules.decide(new GuildRequest.Invite(OWNER, OTHER), state, tiny, NOW);
        assertEquals(GuildResult.Status.GUILD_FULL, invite.result().status());
        assertEquals(2, invite.amount(), "the answer names the cap that was reached");

        GuildRules.Decision accept = GuildRules.decide(new GuildRequest.Accept(OTHER, GUILD_ID), state, tiny, NOW);
        assertEquals(GuildResult.Status.GUILD_FULL, accept.result().status());
    }

    @Test
    void acceptNeedsAPendingInviteAndDeclineOnlyRemovesOne() {
        GuildState state = stateWith(guild("Nusa", OWNER, Map.of()));
        assertEquals(GuildResult.Status.NO_INVITE, GuildRules.decide(
                new GuildRequest.Accept(OTHER, GUILD_ID), state, CONFIG, NOW).result().status());

        GuildState invited = state.withInvite(GUILD_ID, OTHER);
        GuildRules.Decision accepted = GuildRules.decide(
                new GuildRequest.Accept(OTHER, GUILD_ID), invited, CONFIG, NOW);
        assertTrue(accepted.allowed());
        assertEquals(GuildResult.Status.JOINED, accepted.result().status());
        assertEquals(GuildRole.MEMBER, accepted.guild().roleOf(OTHER).orElseThrow());

        GuildRules.Decision declined = GuildRules.decide(
                new GuildRequest.Decline(OTHER, GUILD_ID), invited, CONFIG, NOW);
        assertTrue(declined.allowed());
        assertEquals(GuildResult.Status.DECLINED, declined.result().status());
    }

    @Test
    void theOwnerCannotLeaveAndAMemberCan() {
        GuildState state = stateWith(guild("Nusa", OWNER, Map.of(MEMBER, GuildRole.MEMBER)));

        assertEquals(GuildResult.Status.OWNER_CANNOT_LEAVE, GuildRules.decide(
                new GuildRequest.Leave(OWNER), state, CONFIG, NOW).result().status());

        GuildRules.Decision left = GuildRules.decide(new GuildRequest.Leave(MEMBER), state, CONFIG, NOW);
        assertTrue(left.allowed());
        assertEquals(GuildResult.Status.LEFT, left.result().status());
        assertFalse(left.guild().isMember(MEMBER));
        assertEquals(1, left.guild().memberCount());
    }

    @Test
    void onlyTheOwnerKicksAndOnlyAPlainMember() {
        GuildState state = stateWith(guild("Nusa", OWNER, Map.of(MEMBER, GuildRole.MEMBER, OTHER, GuildRole.MEMBER)));

        assertEquals(GuildResult.Status.NOT_OWNER, GuildRules.decide(
                new GuildRequest.Kick(MEMBER, OTHER), state, CONFIG, NOW).result().status());
        assertEquals(GuildResult.Status.CANNOT_KICK_SELF, GuildRules.decide(
                new GuildRequest.Kick(OWNER, OWNER), state, CONFIG, NOW).result().status());

        GuildRules.Decision kicked = GuildRules.decide(new GuildRequest.Kick(OWNER, MEMBER), state, CONFIG, NOW);
        assertTrue(kicked.allowed());
        assertEquals(GuildResult.Status.KICKED, kicked.result().status());
        assertFalse(kicked.guild().isMember(MEMBER));
    }

    @Test
    void ownershipMovesToAMemberAndTheOldOwnerBecomesAMember() {
        GuildState state = stateWith(guild("Nusa", OWNER, Map.of(MEMBER, GuildRole.MEMBER)));

        assertEquals(GuildResult.Status.TRANSFER_SELF, GuildRules.decide(
                new GuildRequest.Transfer(OWNER, OWNER), state, CONFIG, NOW).result().status());
        assertEquals(GuildResult.Status.TARGET_NOT_MEMBER, GuildRules.decide(
                new GuildRequest.Transfer(OWNER, OTHER), state, CONFIG, NOW).result().status());
        assertEquals(GuildResult.Status.NOT_OWNER, GuildRules.decide(
                new GuildRequest.Transfer(MEMBER, OWNER), state, CONFIG, NOW).result().status());

        GuildRules.Decision moved = GuildRules.decide(new GuildRequest.Transfer(OWNER, MEMBER), state, CONFIG, NOW);
        assertTrue(moved.allowed());
        assertEquals(GuildResult.Status.OWNERSHIP_TRANSFERRED, moved.result().status());
        assertEquals(MEMBER, moved.guild().ownerId());
        assertEquals(GuildRole.MEMBER, moved.guild().roleOf(OWNER).orElseThrow());
    }

    @Test
    void aGuildWithoutExactlyOneOwnerCannotBeConstructed() {
        Map<UUID, GuildRole> noOwner = new LinkedHashMap<>();
        noOwner.put(MEMBER, GuildRole.MEMBER);
        assertThrows(IllegalArgumentException.class, () -> new Guild(GUILD_ID, "Nusa", "nusa", "", noOwner, 0,
                OPERATION, NOW));

        Map<UUID, GuildRole> twoOwners = new LinkedHashMap<>();
        twoOwners.put(OWNER, GuildRole.OWNER);
        twoOwners.put(MEMBER, GuildRole.OWNER);
        assertThrows(IllegalArgumentException.class, () -> new Guild(GUILD_ID, "Nusa", "nusa", "", twoOwners, 0,
                OPERATION, NOW));
    }

    @Test
    void aPlayerInTwoGuildsIsRejectedAsCorruptState() {
        Guild first = guild("First", OWNER, Map.of());
        Guild second = new Guild(UUID.randomUUID(), "Second", "second", "", Map.of(OWNER, GuildRole.OWNER), 0,
                OPERATION, NOW);
        assertThrows(IllegalArgumentException.class, () -> GuildState.of(List.of(first, second), Map.of()));
    }

    @Test
    void everyRefusalHasText() {
        for (GuildResult.Status status : GuildResult.Status.values()) {
            GuildResult result = status.changed()
                    ? GuildResult.guild(status, guild("Nusa", OWNER, Map.of()), 7)
                    : GuildResult.of(status, "detail");
            String text = com.dave.nusacore.core.message.GuildText.of(result).getString();
            assertFalse(text.isBlank(), status + " must render text");
            assertFalse(text.startsWith("nusacore."), status + " must not fall back to its key");
        }
    }

    @Test
    void aFullGuildMessageNamesTheGuildAndTheCap() {
        GuildConfig tiny = new GuildConfig(OptionalLong.of(500), OptionalLong.of(100), OptionalLong.of(50),
                OptionalInt.of(50), OptionalInt.of(2));
        GuildState state = stateWith(guild("Nusa", OWNER, Map.of(MEMBER, GuildRole.MEMBER)));

        GuildRules.Decision decision = GuildRules.decide(new GuildRequest.Invite(OWNER, OTHER), state, tiny, NOW);

        assertNotNull(decision.result().guild(), "the refusal must name the guild it belongs to");
        String text = com.dave.nusacore.core.message.GuildText.of(decision.result()).getString();
        assertTrue(text.contains("Nusa"), text);
        assertTrue(text.contains("2"), text);
    }

    // ---------------------------------------------------------------------------------------------------------

    private static GuildState stateWith(Guild guild) {
        return GuildState.of(List.of(guild), Map.of());
    }

    private static Guild guild(String name, UUID owner, Map<UUID, GuildRole> others) {
        Map<UUID, GuildRole> members = new LinkedHashMap<>();
        members.put(owner, GuildRole.OWNER);
        members.putAll(others);
        return new Guild(GUILD_ID, name, GuildNames.key(name), "", members, 500, OPERATION, NOW);
    }

}
