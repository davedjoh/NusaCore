package com.dave.nusacore.core.transport;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The licence rules as pure functions.
 *
 * <p>These are the rules GQ-071 names: one owner per animal, a cap the server sets, no refund on release, and the
 * protection question answered from the committed state.
 */
class TransportRulesTest {
    private static final UUID OWNER = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID OTHER = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID HORSE = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID DONKEY = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final Instant NOW = Instant.parse("2026-06-01T10:00:00Z");

    private static TransportRegistration registration(UUID entity, UUID owner) {
        return new TransportRegistration(entity, owner, "minecraft:horse", NOW, UUID.randomUUID());
    }

    @Test
    void anUnpricedPolicySellsNothing() {
        TransportRules.Decision decision = TransportRules.decideRegister(
                TransportState.empty(), OWNER, HORSE, TransportPolicy.none());

        assertFalse(decision.allowed());
        assertEquals(TransportResult.Status.NOT_CONFIGURED, decision.status());
    }

    @Test
    void aFreeAnimalCanBeRegistered() {
        TransportRules.Decision decision = TransportRules.decideRegister(
                TransportState.empty(), OWNER, HORSE, new TransportPolicy(500, 0));

        assertTrue(decision.allowed());
        assertEquals(TransportResult.Status.REGISTERED, decision.status());
    }

    @Test
    void anAnimalWithAnOwnerCannotBeRegisteredAgain() {
        TransportState state = TransportState.empty().with(registration(HORSE, OWNER));

        TransportRules.Decision decision = TransportRules.decideRegister(
                state, OTHER, HORSE, new TransportPolicy(500, 0));

        assertFalse(decision.allowed());
        assertEquals(TransportResult.Status.ALREADY_REGISTERED, decision.status(),
                "one animal, one owner, even for the owner repeating the command");
    }

    @Test
    void theCapStopsTheNextPurchaseButNotTheOnesInsideIt() {
        TransportState state = TransportState.empty()
                .with(registration(HORSE, OWNER))
                .with(registration(DONKEY, OWNER));
        TransportPolicy capped = new TransportPolicy(500, 2);

        assertFalse(TransportRules.decideRegister(state, OWNER, UUID.randomUUID(), capped).allowed());
        assertEquals(TransportResult.Status.LIMIT_REACHED,
                TransportRules.decideRegister(state, OWNER, UUID.randomUUID(), capped).status());

        // Another player has their own allowance.
        assertTrue(TransportRules.decideRegister(state, OTHER, UUID.randomUUID(), capped).allowed());
    }

    @Test
    void aZeroCapMeansUnlimited() {
        TransportState state = TransportState.empty();
        for (int index = 0; index < 50; index++) {
            state = state.with(registration(UUID.randomUUID(), OWNER));
        }

        assertTrue(TransportRules.decideRegister(state, OWNER, UUID.randomUUID(), new TransportPolicy(500, 0))
                .allowed());
    }

    @Test
    void onlyTheOwnerMayRelease() {
        TransportState state = TransportState.empty().with(registration(HORSE, OWNER));

        assertTrue(TransportRules.decideRelease(state, OWNER, HORSE).allowed());
        assertEquals(TransportResult.Status.RELEASED, TransportRules.decideRelease(state, OWNER, HORSE).status());

        TransportRules.Decision stranger = TransportRules.decideRelease(state, OTHER, HORSE);
        assertFalse(stranger.allowed());
        assertEquals(TransportResult.Status.NOT_OWNER, stranger.status());
    }

    @Test
    void releasingSomethingUnregisteredIsRefusedRatherThanIgnored() {
        TransportRules.Decision decision = TransportRules.decideRelease(
                TransportState.empty(), OWNER, HORSE);

        assertFalse(decision.allowed());
        assertEquals(TransportResult.Status.UNKNOWN_TRANSPORT, decision.status());
    }

    @Test
    void protectionAnswersOnlyForAnimalsOwnedBySomebodyElse() {
        TransportState state = TransportState.empty().with(registration(HORSE, OWNER));

        assertTrue(TransportRules.ownedByAnother(state, HORSE, OTHER), "a stranger is barred");
        assertFalse(TransportRules.ownedByAnother(state, HORSE, OWNER), "the owner is not");
        assertFalse(TransportRules.ownedByAnother(state, DONKEY, OTHER), "an unregistered animal is nobody's");
    }

    @Test
    void stateCountsAndListsOneOwnersAnimals() {
        TransportState state = TransportState.empty()
                .with(registration(HORSE, OWNER))
                .with(registration(DONKEY, OWNER))
                .with(registration(UUID.randomUUID(), OTHER));

        assertEquals(2, state.countOfOwner(OWNER));
        assertEquals(1, state.countOfOwner(OTHER));
        assertEquals(2, state.ofOwner(OWNER).size());
        assertEquals(3, state.all().size());
    }

    @Test
    void removingAnAbsentRegistrationChangesNothing() {
        TransportState state = TransportState.empty().with(registration(HORSE, OWNER));

        assertSame(state, state.without(DONKEY));
        assertEquals(0, state.without(HORSE).all().size());
    }

    @Test
    void aPolicyRejectsAnImpossibleCapOrPrice() {
        assertThrows(IllegalArgumentException.class, () -> new TransportPolicy(-1, 0));
        assertThrows(IllegalArgumentException.class, () -> new TransportPolicy(500, -1));
        assertThrows(IllegalArgumentException.class, () -> new TransportPolicy(500, TransportPolicy.MAX_CAP + 1));
    }
}
