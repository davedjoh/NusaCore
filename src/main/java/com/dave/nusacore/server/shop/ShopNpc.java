package com.dave.nusacore.server.shop;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.phys.AABB;

import java.util.List;

/**
 * The shop keeper: a villager that cannot move, cannot be hurt, and answers a right click with the shop.
 *
 * <p>It is a vanilla villager with a tag rather than a new entity type or a dependency on an NPC mod. Three reasons:
 * a tag needs no registry entry, no client mod, and no protocol of its own; the entity already syncs to every vanilla
 * client, so a player without NusaCore on their client still sees a person standing there; and the mod's own
 * interaction hook can claim the right click before the trade screen opens.
 *
 * <p>What it deliberately is not: a trader. Its vanilla offers stay empty, and {@link ShopMenuRuntime} cancels the
 * interaction before the trade screen is built, so there is exactly one way to sell — the NusaCore shop, which knows
 * about Scrip and the per-seller price (GQ-064).
 *
 * <p>The tag is stored in the entity's {@code Tags} list, which is part of its NBT, so a keeper survives a restart and
 * a chunk unload without any extra table.
 */
final class ShopNpc {
    /** The tag that marks an entity as a shop keeper. Lowercase and namespaced by convention. */
    static final String TAG = "nusacore_shop_keeper";

    /** How far {@code /shop npc remove} looks for keepers, in blocks. */
    static final double REMOVE_RADIUS = 8.0;

    private ShopNpc() {
    }

    /** True when this entity is a shop keeper, whatever its type. */
    static boolean isKeeper(Entity entity) {
        return entity != null && entity.getTags().contains(TAG);
    }

    /**
     * Places a keeper where the player is standing.
     *
     * @return the keeper, or empty when the entity could not be created or added to the world
     */
    static java.util.Optional<Villager> spawn(ServerPlayer player, String name) {
        if (!(player.level() instanceof ServerLevel level)) return java.util.Optional.empty();
        Villager keeper = EntityType.VILLAGER.create(level);
        if (keeper == null) return java.util.Optional.empty();
        BlockPos pos = player.blockPosition();
        keeper.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, player.getYRot(), 0f);
        keeper.setNoAi(true);
        keeper.setInvulnerable(true);
        keeper.setPersistenceRequired();
        keeper.setSilent(true);
        keeper.setCanPickUpLoot(false);
        keeper.setCustomName(Component.literal(name));
        keeper.setCustomNameVisible(true);
        keeper.addTag(TAG);
        // A keeper is a fixture, not livestock: no baby, no breeding, no wandering off.
        keeper.setAge(0);
        if (!level.addFreshEntity(keeper)) return java.util.Optional.empty();
        return java.util.Optional.of(keeper);
    }

    /** Every keeper within {@link #REMOVE_RADIUS} of the player, nearest first. */
    static List<Villager> nearby(ServerPlayer player) {
        AABB box = player.getBoundingBox().inflate(REMOVE_RADIUS);
        return player.level().getEntitiesOfClass(Villager.class, box, ShopNpc::isKeeper);
    }

    /**
     * Removes every keeper near the player.
     *
     * @return how many were removed
     */
    static int removeNearby(ServerPlayer player) {
        int removed = 0;
        for (Villager keeper : nearby(player)) {
            keeper.discard();
            removed++;
        }
        return removed;
    }
}
