package com.dave.nusacore.server.tax;

import com.dave.nusacore.core.claim.Claim;
import com.dave.nusacore.core.claim.ClaimKey;
import com.dave.nusacore.core.claim.ClaimOwner;
import com.dave.nusacore.core.claim.ClaimStore;
import com.dave.nusacore.core.guild.Guild;
import com.dave.nusacore.core.guild.GuildService;
import com.dave.nusacore.core.tax.TaxKind;
import com.dave.nusacore.core.tax.TaxRules;
import com.dave.nusacore.core.tax.TaxableObject;
import com.dave.nusacore.server.storage.ClaimStorageLifecycle;
import com.dave.nusacore.server.storage.GuildStorageLifecycle;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Gathers the objects tax can bill, from the claim and guild caches.
 *
 * <p>The tax engine is deliberately ignorant of claims and guilds: it receives a list of {@link TaxableObject} and
 * decides inside its own transaction which of them has come due. This class is the adapter, and it is the only place
 * that knows how a claim turns into a billable object.
 *
 * <p>Two policy choices live here, and both are stated rather than assumed:
 * <ul>
 *   <li>Every player claim is billed, in every dimension. The distance ring prices the walk from the lobby, which
 *       only exists in the Overworld, so a Nether or End claim is billed at the belt floor rather than at a distance
 *       that would price something other than the walk. Charging nothing would make those dimensions a tax-free
 *       loophole; charging the core or frontier price would invent a walk that does not exist. The belt is the
 *       cheapest configured ring, so this is the smallest correct charge and needs no new price. GQ-065 leaves
 *       cross-dimension billing open, so this is a chosen default, not a settled decision.</li>
 *   <li>An administrator claim is never billed, because it has no player payer and GQ-043 makes the owner pay.</li>
 * </ul>
 *
 * <p>Distance is horizontal, measured from the chunk centre to the lobby anchor, in blocks. Vertical position is
 * ignored: a base at y=-40 and one at y=200 in the same chunk are the same walk from the city.
 */
public final class TaxCandidateSource {
    /** The dimension whose claims are priced by the distance ring. */
    public static final String RING_DIMENSION = "minecraft:overworld";

    private TaxCandidateSource() {
    }

    /** Every billable object right now. Empty when either cache is not ready. */
    public static List<TaxableObject> collect(MinecraftServer server) {
        List<TaxableObject> objects = new ArrayList<>();
        if (server == null) {
            return objects;
        }
        BlockPos anchor = anchor(server);
        collectClaims(objects, anchor);
        collectGuilds(objects);
        return objects;
    }

    /** The lobby/maincity anchor: the Overworld shared spawn, which is what /lobby teleports to. */
    public static BlockPos anchor(MinecraftServer server) {
        if (server.overworld() == null) {
            return BlockPos.ZERO;
        }
        return server.overworld().getSharedSpawnPos();
    }

    private static void collectClaims(List<TaxableObject> objects, BlockPos anchor) {
        ClaimStore store = ClaimStorageLifecycle.store().orElse(null);
        if (store == null || !store.ready()) {
            return;
        }
        objects.addAll(billableClaims(store.cachedClaims(), anchor));
    }

    /**
     * The claims in {@code claims} that tax can bill, with their pricing.
     *
     * <p>Package-private and free of server state so a test can prove every dimension is included and only the
     * Overworld is distance-priced.
     */
    static List<TaxableObject> billableClaims(Collection<Claim> claims, BlockPos anchor) {
        List<TaxableObject> objects = new ArrayList<>();
        for (Claim claim : claims) {
            if (!(claim.owner() instanceof ClaimOwner.Player owner)) {
                continue;
            }
            ClaimKey key = claim.key();
            boolean ringPriced = RING_DIMENSION.equals(key.dimension());
            objects.add(new TaxableObject(
                    TaxKind.ASSET,
                    TaxRules.objectKey(key.dimension(), key.chunkX(), key.chunkZ()),
                    owner.uuid(),
                    claim.createdAt(),
                    ringPriced ? distance(anchor, key) : 0L,
                    ringPriced ? TaxableObject.Pricing.RING : TaxableObject.Pricing.BELT));
        }
        return objects;
    }

    private static void collectGuilds(List<TaxableObject> objects) {
        GuildService guilds = GuildStorageLifecycle.service().orElse(null);
        if (guilds == null || !guilds.ready()) {
            return;
        }
        for (Guild guild : guilds.guilds()) {
            objects.add(new TaxableObject(
                    TaxKind.CLAN,
                    guild.id().toString(),
                    guild.ownerId(),
                    guild.createdAt(),
                    0L));
        }
    }

    /** Horizontal distance from the anchor to the centre of a chunk, in blocks. */
    public static long distance(BlockPos anchor, ClaimKey key) {
        double centreX = key.chunkX() * 16.0 + 8.0;
        double centreZ = key.chunkZ() * 16.0 + 8.0;
        double dx = centreX - anchor.getX();
        double dz = centreZ - anchor.getZ();
        return Math.round(Math.sqrt(dx * dx + dz * dz));
    }
}
