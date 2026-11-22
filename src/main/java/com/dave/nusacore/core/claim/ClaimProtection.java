package com.dave.nusacore.core.claim;

import com.dave.nusacore.core.cache.ClaimCache;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/**
 * The in-memory protection decision.
 *
 * <p>Every check is a chunk-key lookup in {@link ClaimCache}; no check reads storage, so it is safe on the tick
 * thread and on the many callbacks that run during a single interaction.
 *
 * <p>When storage is not ready the answer is deny, not allow. A cache that has not finished loading cannot tell an
 * unclaimed chunk from an unloaded one, and treating that as unclaimed would let the first player through the door
 * grief a claim that simply had not loaded yet. The cost is that building and explosions wait for the initial load,
 * which is the deliberate fail-closed trade.
 *
 * <p>Trusted players receive access only. Ownership, trust management, and unclaiming are checked by
 * {@link ClaimService} and never by this class.
 *
 * <h2>Policy for actions with no player actor</h2>
 *
 * <p>Minecraft events do not always name a player. This slice decides them conservatively rather than skipping
 * them, and the rules are stated here so they are not mistaken for accidents:
 * <ul>
 *   <li>Explosions destroy blocks in a claim only when a player is attributable through the vanilla owner chain
 *       (primed TNT, a projectile, or the player who used a bed or anchor). A creeper, a dispenser, or an
 *       unattributed explosion destroys nothing inside a claim.</li>
 *   <li>Pistons, fluids, dispensers, and droppers never cross a claim border in either direction. A device inside a
 *       claim may still act inside that same claim. Hoppers are the one documented asymmetric vector: they may not
 *       pull from a claim they are not in, but one kept inside a claim may write into a container outside it, because
 *       that takes nothing from anyone.</li>
 *   <li>Fire is the one vector whose policy names an actor, because the alternative locks a claim owner out of their
 *       own fireplace, unlit campfire, and nether portal. A flame a player is behind needs build access where the
 *       block catches fire; a flame with nobody behind it — spread, lightning, lava, or the trail of a burning mob —
 *       is refused inside any claim. See {@link #canIgnite} and {@link #canFireSpread}.</li>
 *   <li>Damage to a non-player entity inside a claim is allowed only when a player is the attacker and that player
 *       has build access. A mob, an unattributed explosion, or any other non-player attacker does nothing inside a
 *       claim. Damage with no attacker at all, such as falling, drowning, or suffocation, is left to vanilla, because
 *       it is not a grief vector a claim can meaningfully own.</li>
 *   <li>Damage to players is never blocked here. This slice adds no PvP flag and no PvP ban; that remains vanilla
 *       behaviour and an explicit product decision later.</li>
 * </ul>
 *
 * <p>Known residual vectors are listed in the README: falling blocks landing inside a claim and mob block breaking
 * that bypasses block events (for example an enderman or a wither) are not covered by this slice.
 */
public final class ClaimProtection {
    private final ClaimCache cache;
    private final BooleanSupplier ready;
    private final Predicate<Entity> bypass;
    private final Predicate<ClaimKey> suspended;

    /**
     * @param cache the committed claim view
     * @param ready whether the initial load finished; false makes every check deny
     * @param bypass the protection-bypass permission, which never grants claim management; it is asked about an
     *     entity so the same predicate answers for a player and for the source entity behind an explosion
     */
    public ClaimProtection(ClaimCache cache, BooleanSupplier ready, Predicate<Entity> bypass) {
        this(cache, ready, bypass, key -> false);
    }

    /**
     * @param suspended whether a claim is suspended for unpaid asset tax (GQ-047). A suspended claim denies every
     *     interaction for anyone without the bypass node, including its owner and anyone trusted; movement is not
     *     blocked here because this class is never asked about walking
     */
    public ClaimProtection(ClaimCache cache, BooleanSupplier ready, Predicate<Entity> bypass,
            Predicate<ClaimKey> suspended) {
        this.cache = Objects.requireNonNull(cache, "cache");
        this.ready = Objects.requireNonNull(ready, "ready");
        this.bypass = Objects.requireNonNull(bypass, "bypass");
        this.suspended = Objects.requireNonNull(suspended, "suspended");
    }

    /**
     * A protection instance that denies every check.
     *
     * <p>Used when storage could not be opened, and while a server is stopping, so a missing claim view is never
     * mistaken for an empty world.
     */
    public static ClaimProtection unavailable() {
        return new ClaimProtection(new ClaimCache(), () -> false, player -> false);
    }

    /** True when the claim view is loaded. */
    public boolean ready() {
        return ready.getAsBoolean();
    }

    // ---------------------------------------------------------------------------------------------------------
    // Player-facing entry points. Each one resolves the dimension and the acting player, then delegates to a pure
    // method that a unit test can call without a running game.
    // ---------------------------------------------------------------------------------------------------------

    /** A block break, place, attack, or entity attack by a player. */
    public boolean canModify(ServerPlayer player, Level level, BlockPos pos, ProtectionAction action) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(pos, "pos");
        Objects.requireNonNull(action, "action");
        return canAccess(player.getUUID(), bypass.test(player), dimensionOf(level), pos, action);
    }

    /**
     * A block write attributed to a player whose level is not at hand.
     *
     * <p>Used by the item-driven write attribution, where only the dimension key of the running level is available
     * at the moment a write is intercepted. The decision is the same as the {@link Level} overload.
     */
    public boolean canModify(ServerPlayer player, String dimension, BlockPos pos, ProtectionAction action) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(pos, "pos");
        Objects.requireNonNull(action, "action");
        return canAccess(player.getUUID(), bypass.test(player), dimension, pos, action);
    }

    /** A block interaction by a player, using the same rules as {@link #canModify}. */
    public boolean canInteract(ServerPlayer player, Level level, BlockPos pos, ProtectionAction action) {
        return canModify(player, level, pos, action);
    }

    /**
     * An item use that starts at {@code clicked} and may affect {@code affected}, which can be in another chunk.
     *
     * <p>Using an item on a block can change the neighbouring block, not only the one that was clicked: a bucket
     * places its source beside the clicked face, flint and steel lights fire beside it, and bonemeal grows the block
     * above. Checking only the clicked position would let a player stand in an unclaimed chunk and act into a claim
     * across the border, so a cross-chunk target needs its own {@link ProtectionAction#USE} grant.
     */
    public boolean canUseAcrossBorder(ServerPlayer player, Level level, BlockPos clicked, BlockPos affected,
            ProtectionAction clickedAction) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(clicked, "clicked");
        Objects.requireNonNull(affected, "affected");
        Objects.requireNonNull(clickedAction, "clickedAction");
        return canUseAcrossBorder(player.getUUID(), bypass.test(player), dimensionOf(level), clicked, affected,
                clickedAction);
    }

    /**
     * Whether an explosion may destroy the block at {@code pos}.
     *
     * <p>A player who caused the explosion, directly or through primed TNT or a projectile, is treated as the actor.
     * A creeper or a dispenser has no player actor, so its explosion cannot destroy blocks in any claim.
     */
    public boolean canExplode(ServerLevel level, BlockPos pos, Entity source) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(pos, "pos");
        Subject actor = actorOf(source);
        return canExplodeAt(actor.id(), actor.bypasses(), dimensionOf(level), pos);
    }

    /**
     * Whether a piston may move or destroy the listed blocks.
     *
     * <p>A piston has no player actor. The rule is a hard boundary: a move is allowed only when the position the
     * block leaves and the position it lands on are both unclaimed, or both in the same claim as the piston. A piston
     * outside a claim can never push into one, a piston in one claim can never push into another or into the
     * wilderness, and a block cannot be dragged or pushed across a border in either direction.
     */
    public boolean canPiston(Level level, BlockPos pistonPos, Direction pushDirection, List<BlockPos> toPush,
            List<BlockPos> toDestroy) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(pistonPos, "pistonPos");
        Objects.requireNonNull(pushDirection, "pushDirection");
        Objects.requireNonNull(toPush, "toPush");
        Objects.requireNonNull(toDestroy, "toDestroy");
        return canPistonMove(dimensionOf(level), pistonPos, pushDirection, toPush, toDestroy);
    }

    /**
     * Whether fluid may spread from {@code source} to {@code target}.
     *
     * <p>Source and target must be both unclaimed or both in the same claim. That permits a claim owner's own water
     * and lava while stopping fluid from an unclaimed neighbour or another claim entering, and equally stops fluid
     * from a claim spilling out into the wilderness.
     */
    public boolean canFluid(Level level, BlockPos source, BlockPos target) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(target, "target");
        return canFluidFlow(dimensionOf(level), source, target);
    }

    /**
     * Whether fire may burn the block at {@code pos}.
     *
     * <p>Fire does not consume blocks inside a claim, including blocks a visitor might ignite, and it does not
     * spread into a claim. This is deliberately conservative: it also stops a claim owner's fireplace from spreading,
     * because vanilla fire carries no actor that could be attributed to the owner.
     */
    public boolean canFire(Level level, BlockPos pos) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(pos, "pos");
        return canBurn(dimensionOf(level), pos);
    }

    /**
     * Whether fire caused by {@code actor} may burn the block at {@code pos}.
     *
     * <p>This is {@link #canIgnite} reached from a call site that already holds the entity responsible for the
     * flame. An explosion that creates fire carries its indirect source, so a flame seed a player is behind is
     * allowed on their own land, while a creeper's or an unattributed one is still refused there.
     *
     * <p>The entity is followed through the vanilla owner chain by {@link #playerActor}. Anything that chain does
     * not resolve to a player — a blaze, a ghast, a creeper — is treated as no actor at all, so it is refused
     * inside a claim and allowed in the wilderness, exactly like the two-argument {@link #canFire}.
     *
     * @param actor the entity behind the fire, or {@code null} for a flame nothing player-like caused
     */
    public boolean canFire(Level level, BlockPos pos, Entity actor) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(pos, "pos");
        Subject resolved = actorOf(actor);
        return canIgnite(resolved.id(), resolved.bypasses(), dimensionOf(level), pos);
    }

    /**
     * Whether fire at {@code firePos} may spread to a neighbour at all.
     *
     * <p>Fire is the one indirect vector whose source needs its own rule, because vanilla creates it through three
     * paths and two of them name only the destination. A flame inside a claim does not spread anywhere: not deeper
     * into the same claim, not out into the wilderness, and not into the claim next door. It still ages out and
     * disappears, because the tick that ages it is a separate call this rule does not touch.
     *
     * <p>That leaves a flame the owner lit as a light or a fireplace. It burns where it was placed and nowhere else,
     * and lighting it is the owner's call in the first place: placing fire goes through the block interaction check,
     * which already requires access at the position that catches fire.
     */
    public boolean canFireSpread(Level level, BlockPos firePos) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(firePos, "firePos");
        return canSpreadFire(dimensionOf(level), firePos);
    }

    /**
     * Whether a hopper may pull from the listed positions.
     *
     * <p>A hopper outside a claim cannot pull from inside one, and a hopper in one claim cannot pull from another.
     * A hopper inside a claim may still pull from unclaimed ground. That last allowance is the one intended
     * asymmetry: the hopper rule guards the source of the items, not both ends of the transfer.
     */
    public boolean canHopper(Level level, BlockPos hopperPos, List<BlockPos> sources) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(hopperPos, "hopperPos");
        Objects.requireNonNull(sources, "sources");
        return canHopperPull(dimensionOf(level), hopperPos, sources);
    }

    /**
     * Whether a dispenser or dropper may emit into {@code target}.
     *
     * <p>A device and its target must be both unclaimed or both in the same claim. A device inside a claim may fire
     * on the rest of that claim but not out of it, and a device outside may not fire into one.
     */
    public boolean canDispense(Level level, BlockPos dispenserPos, BlockPos target) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(dispenserPos, "dispenserPos");
        Objects.requireNonNull(target, "target");
        return canDispenseAt(dimensionOf(level), dispenserPos, target);
    }

    /**
     * Whether a projectile may interact with the block at {@code pos}.
     *
     * <p>A projectile with a player owner is judged as that player. A projectile with no player owner, such as one
     * fired by a dispenser or a skeleton, cannot interact with a claimed block.
     */
    public boolean canProjectile(ServerLevel level, BlockPos pos, Entity owner) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(pos, "pos");
        Subject actor = actorOf(owner);
        return canProjectileHit(actor.id(), actor.bypasses(), dimensionOf(level), pos);
    }

    /**
     * Whether damage to an entity is allowed.
     *
     * <p>Damage to players is never blocked here: this slice does not introduce a PvP ban. Damage to a non-player
     * entity inside a claim needs a player attacker with build access. A non-player attacker, such as a mob or an
     * unattributed explosion, is refused inside a claim. Damage with no attacker at all is environmental and stays
     * vanilla.
     */
    public boolean canDamage(ServerLevel level, Entity victim, DamageSource source) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(victim, "victim");
        Objects.requireNonNull(source, "source");
        if (victim instanceof Player) {
            return true;
        }
        Subject actor = actorOf(source.getEntity());
        if (actor.id() == null) {
            actor = actorOf(source.getDirectEntity());
        }
        boolean hasAttacker = source.getEntity() != null || source.getDirectEntity() != null;
        return canDamageEntity(
                actor.id(),
                actor.bypasses(),
                hasAttacker,
                dimensionOf(level),
                victim.blockPosition());
    }

    /** The claim at a block position, or {@code null} when the chunk is unclaimed. */
    public Claim claimAt(Level level, BlockPos pos) {
        return cache.get(ClaimKeys.at(level, pos)).orElse(null);
    }

    // ---------------------------------------------------------------------------------------------------------
    // Pure decisions. These take a dimension identifier instead of a Level, so they can be exercised without a
    // running game and so no code path can accidentally read a different level than the position it was given.
    // ---------------------------------------------------------------------------------------------------------

    public boolean canAccess(UUID actor, boolean bypasses, String dimension, BlockPos pos, ProtectionAction action) {
        if (!ready.getAsBoolean()) {
            return false;
        }
        Claim claim = claimAt(dimension, pos);
        if (claim == null) {
            return true;
        }
        return allows(claim, actor, bypasses, action);
    }

    public boolean canUseAcrossBorder(UUID actor, boolean bypasses, String dimension, BlockPos clicked, BlockPos affected,
            ProtectionAction clickedAction) {
        if (!canAccess(actor, bypasses, dimension, clicked, clickedAction)) {
            return false;
        }
        if (sameChunk(clicked, affected)) {
            return true;
        }
        return canAccess(actor, bypasses, dimension, affected, ProtectionAction.USE);
    }

    public boolean canExplodeAt(UUID actor, boolean bypasses, String dimension, BlockPos pos) {
        if (!ready.getAsBoolean()) {
            return false;
        }
        Claim claim = claimAt(dimension, pos);
        if (claim == null) {
            return true;
        }
        return actor != null && allows(claim, actor, bypasses, ProtectionAction.BUILD);
    }

    public boolean canPistonMove(String dimension, BlockPos pistonPos, Direction pushDirection, List<BlockPos> toPush,
            List<BlockPos> toDestroy) {
        if (!ready.getAsBoolean()) {
            return false;
        }
        Claim pistonClaim = claimAt(dimension, pistonPos);
        for (BlockPos pos : toPush) {
            BlockPos landing = pos.relative(pushDirection);
            // The block leaves its old position and lands one step along the push direction. Both ends must match:
            // a move is allowed only from unclaimed ground to unclaimed ground, or within one and the same claim.
            // Allowing an unclaimed destination outright would let a piston inside a claim push a claimed block out
            // into the wilderness, which no longer crosses a border inward but still crosses it.
            if (!sameClaimState(pistonClaim, claimAt(dimension, pos))
                    || !sameClaimState(pistonClaim, claimAt(dimension, landing))) {
                return false;
            }
        }
        for (BlockPos pos : toDestroy) {
            if (!sameClaimState(pistonClaim, claimAt(dimension, pos))) {
                return false;
            }
        }
        return true;
    }

    public boolean canFluidFlow(String dimension, BlockPos source, BlockPos target) {
        if (!ready.getAsBoolean()) {
            return false;
        }
        // The rule is symmetric: source and target are both unclaimed, or both in the same claim. Allowing an
        // unclaimed target outright would let a claim owner flood, lava-cast, or waterlog the wilderness next door.
        return sameClaimState(claimAt(dimension, source), claimAt(dimension, target));
    }

    public boolean canBurn(String dimension, BlockPos pos) {
        if (!ready.getAsBoolean()) {
            return false;
        }
        return claimAt(dimension, pos) == null;
    }

    /**
     * Whether a block mutation with no player behind it may change {@code pos}.
     *
     * <p>This is the single rule for every automatic vector that is not a player, an explosion, or a fluid: a mob
     * breaking, eating, trampling, growing, or placing a block, a falling block landing, and a snow golem's trail.
     * It is the same answer as {@link #canBurn} — a claimed position refuses, an unclaimed one allows — and it exists
     * under its own name so a call site states which vector it is closing instead of borrowing the fire rule.
     *
     * <p>Readiness is part of the answer, so a storage failure denies these mutations rather than treating the world
     * as unclaimed.
     */
    public boolean canEnvironmentModify(Level level, BlockPos pos) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(pos, "pos");
        return canEnvironmentModify(dimensionOf(level), pos);
    }

    /** {@link #canEnvironmentModify(Level, BlockPos)} for a caller that already resolved the dimension key. */
    public boolean canEnvironmentModify(String dimension, BlockPos pos) {
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(pos, "pos");
        if (!ready.getAsBoolean()) {
            return false;
        }
        return claimAt(dimension, pos) == null;
    }

    /**
     * Whether a fire actor may create or extend fire at {@code pos}.
     *
     * <p>Fire is the one indirect vector with a policy that names an actor, because the alternative locks the claim
     * owner out of their own fireplace, unlit campfire, and nether portal. Two cases:
     * <ul>
     *   <li>A player actor, or the owner chain behind one (a primed TNT they lit, a projectile they fired), needs
     *       build access at the position, exactly like placing a block.</li>
     *   <li>No player actor at all — lightning, lava, a burning entity's trail — is refused whenever the position is
     *       inside any claim.</li>
     * </ul>
     *
     * <p>The actor is judged on the fire's own position, never on where the flame came from. Judging the source
     * would let a player standing in the wilderness light a claim edge from outside.
     *
     * @param actor the player responsible for this fire, or {@code null} when nothing player-like caused it
     * @param bypasses whether that player holds the protection bypass
     */
    public boolean canIgnite(UUID actor, boolean bypasses, String dimension, BlockPos pos) {
        if (!ready.getAsBoolean()) {
            return false;
        }
        return canIgniteAt(claimAt(dimension, pos), actor, bypasses);
    }

    private boolean canIgniteAt(Claim claim, UUID actor, boolean bypasses) {
        if (claim == null) {
            return true;
        }
        // Without a player there is nobody to weigh against the claim's access list, so a claimed position refuses.
        return actor != null && allows(claim, actor, bypasses, ProtectionAction.BUILD);
    }

    public boolean canSpreadFire(String dimension, BlockPos firePos) {
        if (!ready.getAsBoolean()) {
            return false;
        }
        return claimAt(dimension, firePos) == null;
    }

    /**
     * Whether a hopper may pull from the listed positions.
     *
     * <p>This check is deliberately asymmetric, unlike the piston, fluid, and dispenser rules. A hopper written from
     * inside a claim into a container outside it is vanilla automation of the owner's own items and takes nothing
     * from anyone, so it is allowed. The direction that matters is the theft direction: a hopper outside a claim, or
     * in another claim, may not pull from a claimed source.
     */
    public boolean canHopperPull(String dimension, BlockPos hopperPos, List<BlockPos> sources) {
        if (!ready.getAsBoolean()) {
            return false;
        }
        Claim hopperClaim = claimAt(dimension, hopperPos);
        for (BlockPos source : sources) {
            Claim sourceClaim = claimAt(dimension, source);
            if (sourceClaim == null) {
                continue;
            }
            if (hopperClaim == null || !hopperClaim.key().equals(sourceClaim.key())) {
                return false;
            }
        }
        return true;
    }

    public boolean canDispenseAt(String dimension, BlockPos dispenserPos, BlockPos target) {
        if (!ready.getAsBoolean()) {
            return false;
        }
        // The rule is symmetric: a device and its target are both unclaimed, or both in the same claim. Allowing an
        // unclaimed target outright would let a device inside a claim fire, drop, or place into the wilderness.
        return sameClaimState(claimAt(dimension, dispenserPos), claimAt(dimension, target));
    }

    public boolean canProjectileHit(UUID actor, boolean bypasses, String dimension, BlockPos pos) {
        if (!ready.getAsBoolean()) {
            return false;
        }
        Claim claim = claimAt(dimension, pos);
        if (claim == null) {
            return true;
        }
        return actor != null && allows(claim, actor, bypasses, ProtectionAction.BUILD);
    }

    /**
     * The damage rule without a game object.
     *
     * @param actor the attacking player, or {@code null} when the attacker is not a player
     * @param bypasses whether the attacking player holds the protection bypass
     * @param hasAttacker whether the damage source named any attacker at all; false means environmental damage
     * @param victimPos the victim's block position
     */
    public boolean canDamageEntity(UUID actor, boolean bypasses, boolean hasAttacker, String dimension, BlockPos victimPos) {
        if (!ready.getAsBoolean()) {
            return false;
        }
        Claim claim = claimAt(dimension, victimPos);
        if (claim == null) {
            return true;
        }
        if (actor != null) {
            return allows(claim, actor, bypasses, ProtectionAction.BUILD);
        }
        // No player attacker. Environmental damage has no attacker to judge and stays vanilla; a named non-player
        // attacker is refused, so a mob or an unattributed explosion cannot clear out a claim's animals.
        return !hasAttacker;
    }

    private Claim claimAt(String dimension, BlockPos pos) {
        return cache.get(ClaimKeys.at(dimension, pos)).orElse(null);
    }

    /**
     * The hard-boundary rule for every automatic vector: both ends unclaimed, or both ends in the same claim.
     *
     * <p>An unclaimed end never matches a claimed one, in either direction. Claim management can make this false
     * between two calls, so callers look up each position once and compare the results.
     */
    private static boolean sameClaimState(Claim first, Claim second) {
        if (first == null || second == null) {
            return first == second;
        }
        return first.key().equals(second.key());
    }

    private boolean allows(Claim claim, UUID actor, boolean bypasses, ProtectionAction action) {
        if (bypasses) {
            return true;
        }
        // GQ-047: a claim suspended for unpaid asset tax denies everyone without the bypass node, owner and trusted
        // included. Walking through is not decided here, so this never runs for movement.
        if (suspended.test(claim.key())) {
            return false;
        }
        if (claim.owner() instanceof ClaimOwner.Player owner && owner.uuid().equals(actor)) {
            return true;
        }
        return claim.trustedPermissions(actor).contains(action.permission());
    }

    private static boolean sameChunk(BlockPos first, BlockPos second) {
        return (first.getX() >> 4) == (second.getX() >> 4) && (first.getZ() >> 4) == (second.getZ() >> 4);
    }

    private static String dimensionOf(Level level) {
        return ClaimKeys.dimensionOf(level);
    }

    /**
     * A resolved protection actor: the player identity behind an entity, and whether that player holds the bypass.
     *
     * <p>Both fields come from one walk of the owner chain, so a decision never asks the permission provider about a
     * primed TNT or a projectile — a mob-like entity has no player adapter there and would answer "denied" even for
     * an administrator, which is not what {@link #bypass} means.
     */
    private record Subject(UUID uuid, boolean bypasses) {
        static final Subject NONE = new Subject(null, false);

        /** The resolved player id, or {@code null} when nothing player-like caused the action. */
        UUID id() {
            return uuid;
        }
    }

    /** Resolves the player behind an entity and that player's bypass flag in a single walk of the owner chain. */
    private Subject actorOf(Entity entity) {
        Optional<Entity> player = playerBehind(entity);
        if (player.isEmpty()) {
            return Subject.NONE;
        }
        Entity resolved = player.get();
        return new Subject(resolved.getUUID(), bypass.test(resolved));
    }

    /**
     * The player behind an entity, following the vanilla owner chain that explosions and projectiles already use.
     *
     * <p>Package-private and free of game state beyond the entity it is handed, so the chain can be exercised
     * without a running server. The player is returned rather than only its id because {@link #bypass} must be asked
     * about the player: permission providers resolve entities that are players, not the TNT or arrow that player
     * threw.
     *
     * @return the player, or empty when the entity is not a player and does not belong to one
     */
    static Optional<Entity> playerBehind(Entity entity) {
        if (entity instanceof Player player) {
            return Optional.of(player);
        }
        if (entity instanceof PrimedTnt tnt && tnt.getOwner() instanceof Player player) {
            return Optional.of(player);
        }
        if (entity instanceof Projectile projectile && projectile.getOwner() instanceof Player player) {
            return Optional.of(player);
        }
        return Optional.empty();
    }
}
