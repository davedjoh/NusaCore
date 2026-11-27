package com.dave.nusacore.core.claim;

import com.dave.nusacore.core.cache.ClaimCache;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The protection decision, exercised through the pure production methods so no running game is needed.
 *
 * <p>Every test states a position inside or outside a claim and the actor, then asserts the decision. The checks
 * cover the direct player paths, the indirect vectors that cross a claim border, the non-player policy, and the
 * fail-closed behaviour before the claim view is ready.
 */
class ClaimProtectionTest {
    private static final UUID OWNER = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private static final UUID TRUSTED_BUILD = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");
    private static final UUID TRUSTED_CONTAINERS = UUID.fromString("bbbbbbbb-cccc-dddd-eeee-ffffffffffff");
    private static final UUID TRUSTED_USE = UUID.fromString("cccccccc-dddd-eeee-ffff-000000000000");
    private static final UUID STRANGER = UUID.fromString("dddddddd-eeee-ffff-0000-111111111111");
    private static final UUID BYPASS = UUID.fromString("eeeeeeee-ffff-0000-1111-222222222222");
    private static final String OVERWORLD = "minecraft:overworld";
    private static final String NETHER = "minecraft:the_nether";
    private static final Instant CREATED = Instant.parse("2026-01-02T03:04:05Z");

    /** Chunk 0,0 of the overworld, i.e. blocks 0..15. */
    private static final BlockPos INSIDE = new BlockPos(3, 64, 3);
    private static final BlockPos INSIDE_FAR = new BlockPos(15, 70, 15);
    /** Chunk 1,0, just across the eastern border. */
    private static final BlockPos OUTSIDE_EAST = new BlockPos(16, 64, 3);
    private static final BlockPos OUTSIDE_WEST = new BlockPos(-1, 64, 3);

    private final ClaimCache cache = new ClaimCache();
    private final ClaimProtection protection = new ClaimProtection(
            cache, cache::ready, player -> player.getUUID().equals(BYPASS));

    @Test
    void beforeTheInitialLoadEveryCheckDeniesSoAWildernessIsNeverAssumed() {
        assertFalse(protection.canAccess(OWNER, false, OVERWORLD, OUTSIDE_EAST, ProtectionAction.BUILD),
                "an unloaded view must deny even in a chunk nothing claims");
        assertFalse(protection.canAccess(OWNER, false, OVERWORLD, INSIDE, ProtectionAction.BUILD));
        assertFalse(protection.canExplodeAt(OWNER, false, OVERWORLD, INSIDE));
        assertFalse(protection.canPistonMove(OVERWORLD, OUTSIDE_EAST, Direction.WEST,
                List.of(OUTSIDE_EAST), List.of()));
        assertFalse(protection.canFluidFlow(OVERWORLD, OUTSIDE_EAST, INSIDE));
        assertFalse(protection.canBurn(OVERWORLD, INSIDE));
        assertFalse(protection.canSpreadFire(OVERWORLD, INSIDE));
        assertFalse(protection.canIgnite(null, false, OVERWORLD, INSIDE));
        assertFalse(protection.canIgnite(OWNER, false, OVERWORLD, INSIDE));
        assertFalse(protection.canHopperPull(OVERWORLD, OUTSIDE_EAST, List.of(INSIDE)));
        assertFalse(protection.canDispenseAt(OVERWORLD, OUTSIDE_EAST, INSIDE));
        assertFalse(protection.canProjectileHit(OWNER, false, OVERWORLD, INSIDE));
        assertFalse(protection.canDamageEntity(OWNER, false, true, OVERWORLD, INSIDE));
        assertFalse(protection.ready());
    }

    @Test
    void anUnavailableInstanceDeniesEverythingAndNeverBecomesReady() {
        ClaimProtection unavailable = ClaimProtection.unavailable();

        assertFalse(unavailable.ready());
        assertFalse(unavailable.canAccess(OWNER, true, OVERWORLD, OUTSIDE_EAST, ProtectionAction.BUILD),
                "even a bypass holder gets nothing from a missing claim view");
    }

    @Test
    void afterALoadAnUnclaimedChunkIsGenuinelyWilderness() {
        loadWith(playerClaim());

        assertTrue(protection.ready());
        assertTrue(protection.canAccess(STRANGER, false, OVERWORLD, OUTSIDE_EAST, ProtectionAction.BUILD));
        assertTrue(protection.canAccess(STRANGER, false, NETHER, INSIDE, ProtectionAction.BUILD),
                "the same chunk coordinates in another dimension are a different chunk");
    }

    @Test
    void theOwnerMayBuildAndUseInsideButOnlyOwnerManagementExistsElsewhere() {
        loadWith(playerClaim());

        for (ProtectionAction action : ProtectionAction.values()) {
            assertTrue(protection.canAccess(OWNER, false, OVERWORLD, INSIDE, action));
        }
        assertFalse(protection.canAccess(STRANGER, false, OVERWORLD, INSIDE, ProtectionAction.BUILD));
        assertFalse(protection.canAccess(STRANGER, false, OVERWORLD, INSIDE, ProtectionAction.CONTAINERS));
        assertFalse(protection.canAccess(STRANGER, false, OVERWORLD, INSIDE, ProtectionAction.USE));
    }

    @Test
    void trustScopesAreIndependentInTheDecision() {
        loadWith(playerClaim());

        assertTrue(protection.canAccess(TRUSTED_BUILD, false, OVERWORLD, INSIDE, ProtectionAction.BUILD));
        assertFalse(protection.canAccess(TRUSTED_BUILD, false, OVERWORLD, INSIDE, ProtectionAction.CONTAINERS));
        assertFalse(protection.canAccess(TRUSTED_BUILD, false, OVERWORLD, INSIDE, ProtectionAction.USE));

        assertTrue(protection.canAccess(TRUSTED_CONTAINERS, false, OVERWORLD, INSIDE,
                ProtectionAction.CONTAINERS));
        assertFalse(protection.canAccess(TRUSTED_CONTAINERS, false, OVERWORLD, INSIDE, ProtectionAction.BUILD));

        assertTrue(protection.canAccess(TRUSTED_USE, false, OVERWORLD, INSIDE, ProtectionAction.USE));
        assertFalse(protection.canAccess(TRUSTED_USE, false, OVERWORLD, INSIDE, ProtectionAction.BUILD));
    }

    @Test
    void theBypassCoversProtectionWithoutChangingOwnership() {
        loadWith(playerClaim());

        assertTrue(protection.canAccess(BYPASS, true, OVERWORLD, INSIDE, ProtectionAction.BUILD));
        assertTrue(protection.canExplodeAt(BYPASS, true, OVERWORLD, INSIDE));
        assertFalse(protection.canAccess(STRANGER, false, OVERWORLD, INSIDE, ProtectionAction.BUILD),
                "a non-owner without bypass is still refused");
    }

    @Test
    void usingAnItemAcrossTheBorderNeedsUseAccessAtTheAffectedPosition() {
        loadWith(playerClaim());

        // A visitor in the unclaimed chunk beside the claim clicks their own block, but the block the item would
        // change is inside the claim. The clicked position is free, the affected one is not.
        assertFalse(protection.canUseAcrossBorder(STRANGER, false, OVERWORLD, OUTSIDE_EAST, INSIDE_FAR,
                ProtectionAction.USE));

        // The same action by the owner is allowed: ownership covers both positions.
        assertTrue(protection.canUseAcrossBorder(OWNER, false, OVERWORLD, OUTSIDE_EAST, INSIDE_FAR,
                ProtectionAction.USE));

        // A player trusted only to use may do it; one trusted only to build may not.
        assertTrue(protection.canUseAcrossBorder(TRUSTED_USE, false, OVERWORLD, OUTSIDE_EAST, INSIDE_FAR,
                ProtectionAction.USE));
        assertFalse(protection.canUseAcrossBorder(TRUSTED_BUILD, false, OVERWORLD, OUTSIDE_EAST, INSIDE_FAR,
                ProtectionAction.USE));

        // Both positions in the same unclaimed chunk stay free for everyone.
        assertTrue(protection.canUseAcrossBorder(STRANGER, false, OVERWORLD, OUTSIDE_EAST,
                OUTSIDE_EAST.relative(Direction.EAST), ProtectionAction.USE));

        // A visitor clicking a claimed block is refused even when the affected neighbour is unclaimed.
        assertFalse(protection.canUseAcrossBorder(STRANGER, false, OVERWORLD, INSIDE_FAR, OUTSIDE_EAST,
                ProtectionAction.USE));
    }

    @Test
    void explosionsInsideAClaimNeedAnAttributedPlayerWithBuildAccess() {
        loadWith(playerClaim());

        assertTrue(protection.canExplodeAt(OWNER, false, OVERWORLD, INSIDE), "the owner may blow up their own claim");
        assertTrue(protection.canExplodeAt(TRUSTED_BUILD, false, OVERWORLD, INSIDE));
        assertFalse(protection.canExplodeAt(TRUSTED_CONTAINERS, false, OVERWORLD, INSIDE),
                "container trust is not explosive permission");
        assertFalse(protection.canExplodeAt(STRANGER, false, OVERWORLD, INSIDE));
        assertFalse(protection.canExplodeAt(null, false, OVERWORLD, INSIDE),
                "a creeper or dispenser explosion destroys nothing inside a claim");
        assertTrue(protection.canExplodeAt(null, false, OVERWORLD, OUTSIDE_EAST),
                "the same explosion is unaffected outside any claim");
    }

    @Test
    void aPistonCannotPushAcrossAClaimBorderInEitherDirection() {
        loadWith(playerClaim());

        // A piston in unclaimed ground pushing a block further into unclaimed ground is unaffected.
        assertTrue(protection.canPistonMove(OVERWORLD, OUTSIDE_EAST, Direction.EAST,
                List.of(OUTSIDE_EAST.relative(Direction.EAST)), List.of()));

        // A piston outside pushing a claimed block is refused: the block would leave the claim.
        assertFalse(protection.canPistonMove(OVERWORLD, OUTSIDE_WEST, Direction.EAST,
                List.of(INSIDE), List.of()));

        // A piston outside whose unclaimed block would land inside the claim is refused even though the source is
        // unclaimed. This is the border case the destination check exists for.
        BlockPos unclaimedSource = new BlockPos(17, 64, 3);
        assertFalse(protection.canPistonMove(OVERWORLD, unclaimedSource, Direction.WEST,
                List.of(OUTSIDE_EAST), List.of()));

        // A piston in the claim pushing its own block out into the wilderness is refused. Both ends must match:
        // an unclaimed destination does not make a claimed source acceptable. INSIDE_FAR is the last claimed
        // column, so one step east lands in the unclaimed neighbour chunk.
        BlockPos landingOutside = new BlockPos(16, 70, 15);
        assertFalse(protection.canPistonMove(OVERWORLD, INSIDE, Direction.EAST,
                List.of(INSIDE_FAR), List.of()), "a claimed block may not be pushed out of its claim");

        // A piston in the claim destroying an unclaimed block is refused for the same reason.
        assertFalse(protection.canPistonMove(OVERWORLD, INSIDE, Direction.EAST,
                List.of(), List.of(landingOutside)),
                "a claimed piston may not destroy an unclaimed block");

        // A piston in the claim moving its own blocks inside the claim is allowed.
        BlockPos insideSource = INSIDE_FAR.relative(Direction.WEST);
        assertTrue(protection.canPistonMove(OVERWORLD, INSIDE, Direction.EAST,
                List.of(insideSource), List.of()));

        // A block destroyed by a piston push inside the claim, from a piston outside, is refused.
        assertFalse(protection.canPistonMove(OVERWORLD, OUTSIDE_WEST, Direction.EAST,
                List.of(), List.of(INSIDE)));

        // A piston inside the claim cannot destroy an unclaimed block either; the hard boundary is symmetric.
        assertFalse(protection.canPistonMove(OVERWORLD, INSIDE, Direction.EAST,
                List.of(), List.of(OUTSIDE_EAST)));
    }

    @Test
    void aPistonMayDestroyBlocksItPushesInsideItsOwnClaim() {
        loadWith(playerClaim());

        assertTrue(protection.canPistonMove(OVERWORLD, INSIDE, Direction.EAST,
                List.of(INSIDE_FAR.relative(Direction.WEST)), List.of(INSIDE_FAR)));
    }

    @Test
    void aPistonInOneClaimCannotPushIntoAnother() {
        loadWith(playerClaim(), Claim.created(ClaimKey.fromChunk(OVERWORLD, 1, 0), ClaimOwner.ADMIN, CREATED));

        // The block leaves the owner's claim and would land in the other claim.
        assertFalse(protection.canPistonMove(OVERWORLD, INSIDE, Direction.EAST,
                List.of(INSIDE_FAR), List.of()));

        // The source is already in the other claim while the piston is in the owner's claim.
        BlockPos otherClaimBlock = new BlockPos(17, 64, 3);
        assertFalse(protection.canPistonMove(OVERWORLD, INSIDE, Direction.WEST,
                List.of(otherClaimBlock), List.of()));
    }

    @Test
    void fluidMayNotCrossAClaimBorderInEitherDirection() {
        loadWith(playerClaim());

        assertFalse(protection.canFluidFlow(OVERWORLD, OUTSIDE_EAST, INSIDE),
                "water from the unclaimed neighbour may not enter the claim");
        assertFalse(protection.canFluidFlow(OVERWORLD, INSIDE, OUTSIDE_EAST),
                "the claim's own water may not spill out into the wilderness");
        assertTrue(protection.canFluidFlow(OVERWORLD, INSIDE, INSIDE_FAR),
                "the owner's own water keeps flowing inside the claim");
        assertTrue(protection.canFluidFlow(OVERWORLD, OUTSIDE_EAST, OUTSIDE_EAST.relative(Direction.EAST)),
                "unclaimed water keeps flowing through unclaimed ground");
    }

    @Test
    void fluidMayNotFlowBetweenTwoDifferentClaims() {
        loadWith(playerClaim(), Claim.created(ClaimKey.fromChunk(OVERWORLD, 1, 0), ClaimOwner.ADMIN, CREATED));

        assertFalse(protection.canFluidFlow(OVERWORLD, INSIDE_FAR, new BlockPos(16, 70, 15)),
                "water from one claim may not enter another");
    }

    @Test
    void fireDoesNotConsumeBlocksInsideAClaim() {
        loadWith(playerClaim());

        assertFalse(protection.canBurn(OVERWORLD, INSIDE));
        assertTrue(protection.canBurn(OVERWORLD, OUTSIDE_EAST));
    }

    @Test
    void aFlameInsideAClaimSpreadsNowhereAtAll() {
        loadWith(playerClaim());

        assertFalse(protection.canSpreadFire(OVERWORLD, INSIDE),
                "a claim's own fire may not reach its neighbours, inside or outside the border");
        assertFalse(protection.canSpreadFire(OVERWORLD, INSIDE_FAR));
        assertTrue(protection.canSpreadFire(OVERWORLD, OUTSIDE_EAST),
                "ordinary wilderness fire still spreads");
    }

    @Test
    void fireSpreadIsRefusedBeforeTheClaimViewIsReady() {
        assertFalse(protection.canSpreadFire(OVERWORLD, OUTSIDE_EAST),
                "an unloaded cache cannot tell fire in the wilderness from fire in a claim");
    }

    @Test
    void aPlayerBehindTheFlameNeedsBuildAccessWhereTheBlockCatchesFire() {
        loadWith(playerClaim());

        assertTrue(protection.canIgnite(OWNER, false, OVERWORLD, INSIDE),
                "the owner may light a fireplace, campfire, or portal on their own land");
        assertTrue(protection.canIgnite(TRUSTED_BUILD, false, OVERWORLD, INSIDE),
                "a trusted builder may do the same");
        assertTrue(protection.canIgnite(BYPASS, true, OVERWORLD, INSIDE));
        assertTrue(protection.canIgnite(null, false, OVERWORLD, OUTSIDE_EAST),
                "wilderness fire needs no actor");
    }

    @Test
    void aFlameWithNoPlayerBehindItIsRefusedInsideAClaim() {
        loadWith(playerClaim());

        assertFalse(protection.canIgnite(null, false, OVERWORLD, INSIDE),
                "lightning, lava, and a burning mob's trail cannot seed fire on claimed land");
        assertFalse(protection.canIgnite(STRANGER, false, OVERWORLD, INSIDE),
                "a visitor cannot light a claim from inside it");
        assertFalse(protection.canIgnite(TRUSTED_USE, false, OVERWORLD, INSIDE),
                "a use-only trust scope does not include lighting or placing fire");
    }

    @Test
    void lightingIsJudgedOnTheBurningPositionNotOnTheSource() {
        loadWith(playerClaim());

        assertFalse(protection.canIgnite(STRANGER, false, OVERWORLD, INSIDE),
                "a visitor standing outside cannot light the neighbouring claimed block either way round");
        assertTrue(protection.canIgnite(STRANGER, false, OVERWORLD, OUTSIDE_EAST),
                "the same visitor may still light the wilderness they stand in");
    }

    @Test
    void anAdministratorClaimRefusesFireFromEveryoneButBypass() {
        loadWith(Claim.created(ClaimKey.fromChunk(OVERWORLD, 0, 0), ClaimOwner.ADMIN, CREATED));

        assertFalse(protection.canIgnite(null, false, OVERWORLD, INSIDE));
        assertFalse(protection.canIgnite(OWNER, false, OVERWORLD, INSIDE),
                "no player owns an administrator claim");
        assertTrue(protection.canIgnite(BYPASS, true, OVERWORLD, INSIDE));
        assertFalse(protection.canSpreadFire(OVERWORLD, INSIDE));
    }

    @Test
    void aHopperCannotStealAcrossABorderButMayWorkInsideItsOwnClaim() {
        loadWith(playerClaim());

        assertFalse(protection.canHopperPull(OVERWORLD, OUTSIDE_EAST, List.of(INSIDE)),
                "a hopper outside a claim may not pull from inside it");
        assertFalse(protection.canHopperPull(OVERWORLD, OUTSIDE_EAST, List.of(OUTSIDE_EAST, INSIDE)),
                "one item from inside the claim is enough to refuse the whole pull");
        assertTrue(protection.canHopperPull(OVERWORLD, INSIDE, List.of(INSIDE_FAR)),
                "a hopper inside the claim may work inside it");
        assertTrue(protection.canHopperPull(OVERWORLD, INSIDE, List.of(OUTSIDE_EAST)),
                "a hopper inside the claim may also collect from unclaimed ground; this asymmetry is intended");
    }

    @Test
    void aDispenserCannotFireAcrossABorderButMayFireInsideItsOwnClaim() {
        loadWith(playerClaim());

        assertFalse(protection.canDispenseAt(OVERWORLD, OUTSIDE_EAST, INSIDE),
                "a device in the wilderness may not fire into a claim");
        assertFalse(protection.canDispenseAt(OVERWORLD, INSIDE, OUTSIDE_EAST),
                "a device inside a claim may not fire out into the wilderness");
        assertTrue(protection.canDispenseAt(OVERWORLD, OUTSIDE_EAST, OUTSIDE_EAST.relative(Direction.EAST)),
                "a device in the wilderness may still fire at unclaimed ground");
        assertTrue(protection.canDispenseAt(OVERWORLD, INSIDE, INSIDE_FAR),
                "a device inside a claim may still fire within it");
    }

    @Test
    void aDispenserCannotFireBetweenTwoDifferentClaims() {
        loadWith(playerClaim(), Claim.created(ClaimKey.fromChunk(OVERWORLD, 1, 0), ClaimOwner.ADMIN, CREATED));

        assertFalse(protection.canDispenseAt(OVERWORLD, INSIDE_FAR, new BlockPos(16, 70, 15)));
    }

    @Test
    void aProjectileWithoutAPlayerOwnerCannotHitAClaimedBlock() {
        loadWith(playerClaim());

        assertFalse(protection.canProjectileHit(null, false, OVERWORLD, INSIDE));
        assertTrue(protection.canProjectileHit(null, false, OVERWORLD, OUTSIDE_EAST));
        assertTrue(protection.canProjectileHit(OWNER, false, OVERWORLD, INSIDE));
        assertFalse(protection.canProjectileHit(STRANGER, false, OVERWORLD, INSIDE));
    }

    @Test
    void entityDamageInsideAClaimNeedsAPlayerAttackerWithBuildAccess() {
        loadWith(playerClaim());

        assertFalse(protection.canDamageEntity(STRANGER, false, true, OVERWORLD, INSIDE),
                "an uninvited player cannot damage a claimed animal");
        assertTrue(protection.canDamageEntity(TRUSTED_BUILD, false, true, OVERWORLD, INSIDE));
        assertTrue(protection.canDamageEntity(OWNER, false, true, OVERWORLD, INSIDE));
        assertFalse(protection.canDamageEntity(null, false, true, OVERWORLD, INSIDE),
                "a mob or an unattributed explosion cannot clear out a claim");
        assertTrue(protection.canDamageEntity(null, false, false, OVERWORLD, INSIDE),
                "environmental damage with no attacker stays vanilla");
        assertTrue(protection.canDamageEntity(null, false, true, OVERWORLD, OUTSIDE_EAST),
                "damage outside any claim is unaffected");
    }

    @Test
    void anAdministratorClaimProtectsEveryoneIncludingPlayers() {
        loadWith(Claim.created(ClaimKey.fromChunk(OVERWORLD, 0, 0), ClaimOwner.ADMIN, CREATED));

        assertFalse(protection.canAccess(STRANGER, false, OVERWORLD, INSIDE, ProtectionAction.BUILD));
        assertFalse(protection.canAccess(OWNER, false, OVERWORLD, INSIDE, ProtectionAction.BUILD),
                "no player owns an administrator claim, so no player gets automatic access");
        assertTrue(protection.canAccess(BYPASS, true, OVERWORLD, INSIDE, ProtectionAction.BUILD));
    }

    /**
     * The three outcomes the entity-bearing {@code canFire(Level, BlockPos, Entity)} overload can reach, pinned on
     * the pure decision it resolves into.
     *
     * <p>The overload turns an entity into an actor through {@code playerActor}, then reaches exactly this
     * decision. The three named outcomes are asserted again here, next to the overload's own contract, because the
     * overload is the first caller that holds a real entity: the case the policy is written about — a blaze — must
     * land on "no player behind it, refused", not on "the mob's owner allowed".
     */
    @Test
    void theFireActorOverloadReachesOneOfThreeOutcomesOnClaimedLand() {
        loadWith(playerClaim());

        assertTrue(protection.canIgnite(OWNER, false, OVERWORLD, INSIDE),
                "1: a fire seed the claim owner is behind may burn on their own land");
        assertFalse(protection.canIgnite(null, false, OVERWORLD, INSIDE),
                "2: a fire seed with nobody behind it - spread, lightning, lava, a blaze, a ghast - is refused");
        assertFalse(protection.canIgnite(STRANGER, false, OVERWORLD, INSIDE),
                "3: a fire seed another player is behind is refused on land that is not theirs");
    }

    private void loadWith(Claim... claims) {
        cache.loadAll(List.of(claims));
    }

    // ---------------------------------------------------------------------------------------------------------
    // Suspension for unpaid asset tax (GQ-047)
    // ---------------------------------------------------------------------------------------------------------

    @Test
    void aSuspendedClaimDeniesEvenItsOwnerButNeverSomeoneWithBypass() {
        ClaimCache suspendedCache = new ClaimCache();
        suspendedCache.loadAll(List.of(playerClaim()));
        ClaimProtection suspended = new ClaimProtection(
                suspendedCache, suspendedCache::ready, player -> player.getUUID().equals(BYPASS),
                key -> key.equals(ClaimKey.fromChunk(OVERWORLD, 0, 0)));

        for (ProtectionAction action : ProtectionAction.values()) {
            assertFalse(suspended.canAccess(OWNER, false, OVERWORLD, INSIDE, action),
                    "GQ-047: the owner loses interaction too, action " + action);
            assertFalse(suspended.canAccess(TRUSTED_BUILD, false, OVERWORLD, INSIDE, action));
            assertTrue(suspended.canAccess(BYPASS, true, OVERWORLD, INSIDE, action),
                    "only an authorised administrator may act inside a suspended claim");
        }

        assertTrue(suspended.canAccess(OWNER, false, OVERWORLD, OUTSIDE_EAST, ProtectionAction.BUILD),
                "suspension is about one claim, not the whole world");
    }

    @Test
    void anUnsuspendedClaimKeepsTheOwnerAndTrustedAccess() {
        ClaimCache liveCache = new ClaimCache();
        liveCache.loadAll(List.of(playerClaim()));
        ClaimProtection live = new ClaimProtection(
                liveCache, liveCache::ready, player -> player.getUUID().equals(BYPASS), key -> false);

        assertTrue(live.canAccess(OWNER, false, OVERWORLD, INSIDE, ProtectionAction.BUILD));
        assertTrue(live.canAccess(TRUSTED_BUILD, false, OVERWORLD, INSIDE, ProtectionAction.BUILD));
        assertFalse(live.canAccess(STRANGER, false, OVERWORLD, INSIDE, ProtectionAction.BUILD));
    }

    private static Claim playerClaim() {
        return Claim.created(ClaimKey.fromChunk(OVERWORLD, 0, 0), ClaimOwner.player(OWNER), CREATED)
                .withTrust(TRUSTED_BUILD, Set.of(TrustedPermission.BUILD))
                .withTrust(TRUSTED_CONTAINERS, Set.of(TrustedPermission.CONTAINERS))
                .withTrust(TRUSTED_USE, Set.of(TrustedPermission.USE));
    }
}
