package com.dave.nusacore.server.transport;

import com.dave.nusacore.core.message.TransportText;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.core.transport.TransportRequest;
import com.dave.nusacore.core.transport.TransportService;
import com.dave.nusacore.server.storage.TransportStorageLifecycle;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

import org.slf4j.LoggerFactory;

import java.util.Optional;
import java.util.UUID;

/**
 * The live side of transport licences: finding the animal a player means, and keeping other players off it.
 *
 * <p>A licence buys exactly one thing — the animal is yours and nobody else may damage or mount it, wherever it stands.
 * That is the enforcement lever the whole feature rests on. Claims have suspension and clans have debt; without this,
 * a licence fee would be a voluntary donation.
 *
 * <p>Damage from the environment, from a mob, or from a fall is still allowed. The animal remains a living thing that
 * can die, which is what makes the death release path meaningful; making it invulnerable would turn a pet into an
 * indestructible object. The consequence is stated rather than hidden: a determined griefer can still lead a mob to a
 * registered animal. That is the residual vector of this slice.
 */
public final class TransportRuntime {
    /** How far a player may be from the animal they name, in blocks. */
    private static final double REACH = 8.0;

    private static volatile TransportService current;

    private TransportRuntime() {
    }

    /** Publishes the service for this server session and registers the protection hooks. */
    public static void install(TransportService service) {
        current = service;
    }

    /** Drops the service, for a stop or a storage failure. */
    public static void clear() {
        current = null;
    }

    /** The service for this session, or {@code null} before a server starts. */
    public static TransportService get() {
        return current;
    }

    /** Registers the gameplay hooks. Called once from the server entrypoint. */
    public static void installHooks() {
        UseEntityCallback.EVENT.register(TransportRuntime::useEntity);
        ServerLivingEntityEvents.ALLOW_DAMAGE.register(TransportRuntime::allowDamage);
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, damageSource) ->
                releaseOnDeath(entity.getUUID()));
    }

    /**
     * The animal a player is referring to.
     *
     * <p>Riding wins over looking, because a player on a horse is unmistakably talking about that horse. Otherwise the
     * crosshair decides, within {@link #REACH} blocks.
     */
    public static Optional<AbstractHorse> target(ServerPlayer player) {
        Entity vehicle = player.getVehicle();
        if (vehicle instanceof AbstractHorse horse) {
            return Optional.of(horse);
        }
        HitResult hit = player.pick(REACH, 1.0F, false);
        if (hit instanceof EntityHitResult entityHit && entityHit.getEntity() instanceof AbstractHorse horse) {
            return Optional.of(horse);
        }
        return Optional.empty();
    }

    /** True when this entity is registered to somebody other than the player. */
    static boolean ownedByAnother(UUID entityId, UUID player) {
        TransportService service = current;
        return service != null && service.ownedByAnother(entityId, player);
    }

    private static boolean bypasses(Player player) {
        return PermissionNodes.check(player, PermissionNodes.CLAIM_BYPASS);
    }

    /**
     * Blocks a non-owner from mounting or opening a registered animal.
     *
     * <p>{@code InteractionResult.FAIL} rather than {@code PASS} so the click is consumed: a horse with a chest would
     * otherwise fall through to its own inventory screen.
     */
    private static InteractionResult useEntity(Player player, Level level, net.minecraft.world.InteractionHand hand,
            Entity entity, net.minecraft.world.phys.EntityHitResult hitResult) {
        if (level.isClientSide() || !(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResult.PASS;
        }
        if (!(entity instanceof AbstractHorse)) {
            return InteractionResult.PASS;
        }
        if (!ownedByAnother(entity.getUUID(), serverPlayer.getUUID()) || bypasses(serverPlayer)) {
            return InteractionResult.PASS;
        }
        serverPlayer.sendSystemMessage(TransportText.protectedAnimal(ownerNameOf(entity)));
        return InteractionResult.FAIL;
    }

    /**
     * Blocks a non-owner from damaging a registered animal.
     *
     * <p>Only a player attacker is judged. An unattributed source (a fall, lava, a cactus) and a mob attacker both pass,
     * so the animal can still die of the world.
     */
    private static boolean allowDamage(net.minecraft.world.entity.LivingEntity entity,
            net.minecraft.world.damagesource.DamageSource source, float amount) {
        if (!(entity instanceof AbstractHorse)) {
            return true;
        }
        Entity attacker = source.getEntity();
        if (!(attacker instanceof ServerPlayer player)) {
            return true;
        }
        if (bypasses(player)) {
            return true;
        }
        return !ownedByAnother(entity.getUUID(), player.getUUID());
    }

    /**
     * Drops the licence when the animal dies.
     *
     * <p>No refund, and no invoice either — that asymmetry is the reason this feature is a one-time licence rather than
     * a recurring bill.
     */
    static void releaseOnDeath(UUID entityId) {
        TransportService service = current;
        if (service == null || !service.ready()) {
            return;
        }
        if (service.registration(entityId).isEmpty()) {
            return;
        }
        service.apply(new TransportRequest.ReleaseOnDeath(entityId))
                .whenComplete((result, failure) -> {
                    if (failure != null) {
                        LoggerFactory.getLogger("nusacore")
                                .warn("Transport licence {} could not be released on death", entityId, failure);
                    }
                });
    }

    /** The entity type id, for display and audit. */
    public static String typeOf(Entity entity) {
        return BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString();
    }

    /** The owner's name for a message, falling back to the raw id when the profile is not cached. */
    private static String ownerNameOf(Entity entity) {
        TransportService service = current;
        if (service == null) {
            return "another player";
        }
        return service.registration(entity.getUUID())
                .map(registration -> {
                    if (entity.level() instanceof net.minecraft.server.level.ServerLevel level) {
                        ServerPlayer online = level.getServer().getPlayerList()
                                .getPlayer(registration.ownerId());
                        if (online != null) {
                            return online.getName().getString();
                        }
                    }
                    return registration.ownerId().toString();
                })
                .orElse("another player");
    }

    /** Resolves the service for a command that has none yet. */
    static TransportService serviceOrNull() {
        TransportService service = current;
        return service != null ? service : TransportStorageLifecycle.service().orElse(null);
    }
}
