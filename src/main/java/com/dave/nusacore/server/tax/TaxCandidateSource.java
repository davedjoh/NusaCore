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
import java.util.List;

/**
 * Gathers the objects tax can bill, from the claim and guild caches.
 *
 * <p>The tax engine is deliberately ignorant of claims and guilds: it receives a list of {@link TaxableObject} and
 * decides inside its own transaction which of them has come due. This class is the adapter, and it is the only place
 * that knows how a claim turns into a billable object.
 *
 * <p>Two policy choices live here because no decision covers them yet, and both are stated rather than assumed:
 * <ul>
 *   <li>Only Overworld claims are billed. Distance from the lobby is meaningless in the Nether and the End, where
 *       one block is eight or one, so a ring drawn in those dimensions would price something other than the walk.
 *       Those claims are exempt until a decision says otherwise.</li>
 *   <li>An administrator claim is never billed, because it has no player payer and GQ-043 makes the owner pay.</li>
 * </ul>
 *
 * <p>Distance is horizontal, measured from the chunk centre to the lobby anchor, in blocks. Vertical position is
 * ignored: a base at y=-40 and one at y=200 in the same chunk are the same walk from the city.
 */
public final class TaxCandidateSource {
    /** The dimension asset tax applies to. */
    public static final String BILLED_DIMENSION = "minecraft:overworld";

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
        for (Claim claim : store.cachedClaims()) {
            if (!(claim.owner() instanceof ClaimOwner.Player owner)) {
                continue;
            }
            ClaimKey key = claim.key();
            if (!BILLED_DIMENSION.equals(key.dimension())) {
                continue;
            }
            objects.add(new TaxableObject(
                    TaxKind.ASSET,
                    TaxRules.objectKey(key.dimension(), key.chunkX(), key.chunkZ()),
                    owner.uuid(),
                    claim.createdAt(),
                    distance(anchor, key)));
        }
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
