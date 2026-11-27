package com.dave.nusacore.server.tax;

import com.dave.nusacore.core.claim.Claim;
import com.dave.nusacore.core.claim.ClaimKey;
import com.dave.nusacore.core.claim.ClaimOwner;
import com.dave.nusacore.core.tax.TaxableObject;

import net.minecraft.core.BlockPos;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Which claims become billable objects, and how each is priced.
 *
 * <p>The distance ring prices the walk from the lobby, which exists only in the Overworld. A Nether or End claim is
 * still billed, at the belt floor, so no dimension is a tax-free loophole and no walk is invented.
 */
class TaxCandidateSourceTest {
    private static final Instant CREATED = Instant.parse("2026-01-01T00:00:00Z");
    private static final BlockPos ANCHOR = new BlockPos(0, 64, 0);

    @Test
    void everyDimensionIsBillableAndOnlyTheOverworldUsesTheRing() {
        UUID overworldOwner = UUID.randomUUID();
        UUID netherOwner = UUID.randomUUID();
        UUID endOwner = UUID.randomUUID();

        List<TaxableObject> objects = TaxCandidateSource.billableClaims(List.of(
                Claim.created(ClaimKey.fromChunk("minecraft:overworld", 0, 0), ClaimOwner.player(overworldOwner), CREATED),
                Claim.created(ClaimKey.fromChunk("minecraft:the_nether", 400, 0), ClaimOwner.player(netherOwner), CREATED),
                Claim.created(ClaimKey.fromChunk("minecraft:the_end", 0, 0), ClaimOwner.player(endOwner), CREATED),
                Claim.created(ClaimKey.fromChunk("minecraft:the_nether", 1, 1), ClaimOwner.ADMIN, CREATED)), ANCHOR);

        assertEquals(3, objects.size(), "an administrator claim has no player payer and is never billed");

        TaxableObject overworld = find(objects, "minecraft:overworld@0,0");
        assertEquals(TaxableObject.Pricing.RING, overworld.pricing());
        assertEquals(TaxCandidateSource.distance(ANCHOR, ClaimKey.fromChunk("minecraft:overworld", 0, 0)),
                overworld.distanceBlocks());

        TaxableObject nether = find(objects, "minecraft:the_nether@400,0");
        assertEquals(TaxableObject.Pricing.BELT, nether.pricing());
        assertEquals(0L, nether.distanceBlocks(), "a dimension without the ring has no distance to price");

        assertEquals(TaxableObject.Pricing.BELT, find(objects, "minecraft:the_end@0,0").pricing(),
                "the End is billed too, not left as a tax-free dimension");
    }

    private static TaxableObject find(List<TaxableObject> objects, String objectKey) {
        return objects.stream()
                .filter(object -> object.objectKey().equals(objectKey))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no billable object for " + objectKey));
    }
}
