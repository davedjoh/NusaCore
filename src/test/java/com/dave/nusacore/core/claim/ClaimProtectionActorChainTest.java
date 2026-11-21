package com.dave.nusacore.core.claim;

import java.util.UUID;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.projectile.Projectile;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The vanilla owner chain, exercised without a running server.
 *
 * <p>{@link ClaimProtection#playerBehind} is the only place that decides whether an action has a player behind it.
 * Explosions, projectiles, and fire seeds reach it holding a primed TNT, an arrow, or a mob, and every caller above
 * then treats the result as "this player did it" or "nobody did". If the chain quietly stopped following TNT, a
 * player's own explosion would become anonymous and be refused on their own land, which is the regression this class
 * exists to catch.
 *
 * <p>The entities are mocks so the chain can be driven directly. A real {@code ServerPlayer} needs a live
 * {@code MinecraftServer} and {@code ServerLevel}, and a real {@code PrimedTnt} needs a level, so neither can be
 * built in a unit test. The registries are still bootstrapped because loading the entity classes reads them.
 */
class ClaimProtectionActorChainTest {
    private static final UUID OWNER = UUID.fromString("11111111-2222-3333-4444-555555555555");

    @BeforeAll
    static void bootstrapRegistries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void aPlayerIsItsOwnActor() {
        assertEquals(OWNER, idOf(player(OWNER)));
    }

    @Test
    void aPlayersOwnTntStillCarriesThatPlayer() {
        ServerPlayer owner = player(OWNER);
        PrimedTnt tnt = mock(PrimedTnt.class);
        when(tnt.getOwner()).thenReturn(owner);

        assertEquals(OWNER, idOf(tnt),
                "a player's own TNT is attributed to them, so an explosion on their land is not anonymous");
    }

    @Test
    void aPlayersOwnProjectileStillCarriesThatPlayer() {
        ServerPlayer owner = player(OWNER);
        Projectile arrow = mock(Projectile.class);
        when(arrow.getOwner()).thenReturn(owner);

        assertEquals(OWNER, idOf(arrow), "a player's own arrow is attributed to them");
    }

    @Test
    void aMobIsNeverAPlayer() {
        assertNull(idOf(mock(Entity.class)),
                "a creeper, blaze, or ghast carries no player, so it is refused inside a claim");
    }

    @Test
    void tntPrimedByNobodyHasNoPlayerBehindIt() {
        assertNull(idOf(mock(PrimedTnt.class)),
                "unattributed TNT, such as a trap or a world event, is refused inside a claim");
    }

    @Test
    void aMobOwnedProjectileDoesNotBecomeAPlayersProjectile() {
        Projectile arrow = mock(Projectile.class);
        when(arrow.getOwner()).thenReturn(mock(Entity.class));

        assertNull(idOf(arrow), "a skeleton's arrow is not a player's arrow");
    }

    @Test
    void thereIsNoPlayerBehindNothing() {
        assertNull(idOf(null));
    }

    private static UUID idOf(Entity entity) {
        return ClaimProtection.playerBehind(entity).map(Entity::getUUID).orElse(null);
    }

    private static ServerPlayer player(UUID id) {
        ServerPlayer player = mock(ServerPlayer.class);
        when(player.getUUID()).thenReturn(id);
        return player;
    }
}