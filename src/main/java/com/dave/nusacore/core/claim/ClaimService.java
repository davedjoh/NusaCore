package com.dave.nusacore.core.claim;

import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.storage.StorageFailure;
import com.dave.nusacore.core.storage.StorageResult;

import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Claim rules on top of the durable {@link ClaimStore}: the one free chunk per player, owner-only management, and
 * trust changes.
 *
 * <p>The free allowance is one player-owned chunk globally, not one per dimension. Administrator claims are exempt:
 * they have no player owner and are limited only by the chunks they cover.
 *
 * <p>Two kinds of coordination keep those rules true under concurrent requests:
 * <ul>
 *   <li>A per-owner reservation is taken atomically with the cached ownership check before a create starts, and is
 *       released only after the store future completes. The store completes after the cache has been activated, so a
 *       second request cannot slip into the gap between the commit and the cache update, or reserve from a stale
 *       ownership check. Reservations span dimensions because the owner set is not keyed by chunk.</li>
 *   <li>Every mutation of one claim key runs through one serialized tail, so a trust update always reads the claim
 *       the previous update left behind. Without that, two concurrent {@code /trust} calls could each write a copy
 *       that lacks the other player.</li>
 * </ul>
 *
 * <p>Every rule is checked again after the serialization gate opens, because the cache may have changed while the
 * request waited. A rejected request never writes, and a successful result is only produced after the durable commit
 * and cache activation.
 */
public final class ClaimService {
    private final ClaimStore store;
    private final Clock clock;
    private final Predicate<ClaimKey> suspended;
    private final Arrears arrears;
    private final ClaimAllowance allowance;
    private final ClaimBilling billing;

    /** Whether {@code /claim info} should describe the allowance. A test-shaped free service does not. */
    private final boolean reportAllowance;

    /** Guards both coordination maps below. */
    private final Object coordination = new Object();

    /** Players with a create in flight, so two claims cannot both spend the same free allowance. */
    private final Set<UUID> createInFlight = new HashSet<>();

    /** The last queued mutation per key; the next mutation waits for it. */
    private final Map<ClaimKey, CompletableFuture<Void>> keyTails = new HashMap<>();

    public ClaimService(ClaimStore store, Clock clock) {
        this(store, clock, key -> false, key -> OptionalLong.empty());
    }

    /**
     * A service with no claim price: every claim is free and unbounded.
     *
     * <p>This is the shape a test that is not about money uses. A live server builds its service through the
     * {@link #ClaimService(ClaimStore, Clock, Predicate, Arrears, ClaimAllowance, ClaimBilling) full constructor},
     * where a missing config really does disable claiming.
     *
     * @param suspended whether a claim is suspended for unpaid asset tax (GQ-047); the read paths use it so a
     *     suspended claim does not look normal in chat
     * @param arrears what a claim still owes, for the release guard; empty when tax cannot answer
     */
    public ClaimService(ClaimStore store, Clock clock, Predicate<ClaimKey> suspended, Arrears arrears) {
        this(store, clock, suspended, arrears,
                new ClaimAllowance(ClaimAllowance.MAX_FREE_BLOCKS, 0L), ClaimBilling.free(), false);
    }

    /**
     * @param allowance the free area and the price above it, or {@code null} when the server has not configured
     *     claiming; a null allowance refuses every player claim instead of inventing a price
     * @param billing where a charge goes, never null
     */
    public ClaimService(ClaimStore store, Clock clock, Predicate<ClaimKey> suspended, Arrears arrears,
            ClaimAllowance allowance, ClaimBilling billing) {
        this(store, clock, suspended, arrears, allowance, billing, allowance != null);
    }

    private ClaimService(ClaimStore store, Clock clock, Predicate<ClaimKey> suspended, Arrears arrears,
            ClaimAllowance allowance, ClaimBilling billing, boolean reportAllowance) {
        this.store = Objects.requireNonNull(store, "store");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.suspended = Objects.requireNonNull(suspended, "suspended");
        this.arrears = Objects.requireNonNull(arrears, "arrears");
        this.allowance = allowance;
        this.billing = Objects.requireNonNull(billing, "billing");
        this.reportAllowance = reportAllowance;
    }

    /** The committed claim at a key, from the cache only. */
    public Optional<Claim> claimAt(ClaimKey key) {
        return store.findCached(key);
    }

    /**
     * The state of one position for a player: whether claims are loaded, and if so who owns the claim covering it.
     *
     * <p>Readiness is reported separately from ownership on purpose. Before the initial load, or when storage never
     * opened, the honest answer is "unknown", never "unclaimed": telling a player a position is free while the claim
     * view is missing is exactly the mistake protection refuses to make.
     */
    public PositionState positionState(ClaimKey key) {
        Objects.requireNonNull(key, "key");
        String notReady = notReadyMessage();
        if (notReady != null) {
            return new PositionState(notReady, new Object[0], List.of(), false);
        }
        Claim claim = store.findCached(key).orElse(null);
        if (claim == null) {
            return new PositionState(Messages.CLAIM_OWNED_NONE, new Object[0], List.of(), false);
        }
        List<UUID> trusted = List.copyOf(claim.trustedSorted().keySet());
        boolean isSuspended = suspended.test(claim.key());
        if (claim.owner() instanceof ClaimOwner.Player owner) {
            return new PositionState(Messages.CLAIM_OWNED, new Object[] {owner.uuid().toString()}, trusted,
                    isSuspended);
        }
        return new PositionState(Messages.CLAIM_OWNED_ADMIN, new Object[0], trusted, isSuspended);
    }

    /** Status for inspecting a block. Uses the same readiness gate as {@code /claim info}, without player identities. */
    public String inspectMessage(ClaimKey key, UUID viewer) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(viewer, "viewer");
        String notReady = notReadyMessage();
        if (notReady != null) return notReady;

        Claim claim = claimAt(key).orElse(null);
        if (claim == null) return Messages.CLAIM_OWNED_NONE;
        // Suspension outranks ownership: the action bar must not say "yours" for a claim that refuses the owner too.
        if (suspended.test(claim.key())) return Messages.CLAIM_INSPECT_SUSPENDED;
        if (claim.owner() instanceof ClaimOwner.Player owner) {
            return owner.uuid().equals(viewer) ? Messages.CLAIM_INSPECT_OWN : Messages.CLAIM_INSPECT_OTHER;
        }
        return Messages.CLAIM_OWNED_ADMIN;
    }

    private String notReadyMessage() {
        if (store.unavailable()) return Messages.CLAIM_READY_UNAVAILABLE;
        return store.ready() ? null : Messages.CLAIM_READY_LOADING;
    }

    /**
     * One position's answer for a player.
     *
     * @param messageKey the key in {@link Messages}
     * @param arguments values for the key's placeholders
     * @param trusted the trusted players, sorted, empty for an unclaimed position or one with no trust
     * @param suspended true when unpaid asset tax has suspended the claim; false for an unclaimed position
     */
    public record PositionState(String messageKey, Object[] arguments, List<UUID> trusted, boolean suspended) {
        public PositionState {
            Objects.requireNonNull(messageKey, "messageKey");
            arguments = arguments == null ? new Object[0] : arguments.clone();
            trusted = List.copyOf(trusted);
        }
    }

    /**
     * What one claim still owes in tax, for the release guard.
     *
     * <p>Empty means tax cannot answer, which happens while its storage loads, after a storage failure, or when no
     * tax view exists at all. Claim management must not depend on the economy being up: a missing answer therefore
     * permits release, while a reported amount refuses it. The invoice rows are not deleted by a release, so a
     * release during a tax outage does not erase the debt; it only lets the claim be dropped.
     */
    @FunctionalInterface
    public interface Arrears {
        /** The amount still owed on this claim, or empty when tax cannot answer. */
        OptionalLong of(ClaimKey key);
    }

    /** True when the player owns at least one claim, in any dimension. */
    public boolean ownsAnyClaim(UUID player) {
        return !ownedClaims(player).isEmpty();
    }

    /** Every claim this player owns, in every dimension, from the cache only. */
    public List<Claim> ownedClaims(UUID player) {
        Objects.requireNonNull(player, "player");
        if (!store.ready()) return List.of();
        List<Claim> owned = new java.util.ArrayList<>();
        for (Claim claim : store.cachedClaims()) {
            if (claim.owner() instanceof ClaimOwner.Player owner && owner.uuid().equals(player)) {
                owned.add(claim);
            }
        }
        return List.copyOf(owned);
    }

    /**
     * The player's total claimed area in blocks, in every dimension.
     *
     * <p>This is the number the free allowance is spent against, so it is summed across claims rather than read per
     * claim: a player with four small plots has spent exactly as much of their allowance as one player with the same
     * area in one plot.
     */
    public long claimedBlocks(UUID player) {
        long total = 0L;
        for (Claim claim : ownedClaims(player)) {
            total += claim.key().blockCount();
        }
        return total;
    }

    /** One player's allowance position, for {@code /claim info}. */
    public record AllowanceStatus(long claimed, long freeBlocks, long pricePerBlock) {
    }

    /** The allowance and what this player has spent of it, or empty when claiming is not configured. */
    public Optional<AllowanceStatus> allowanceStatus(UUID player) {
        if (allowance == null || !reportAllowance) return Optional.empty();
        return Optional.of(new AllowanceStatus(claimedBlocks(player), allowance.freeBlocks(),
                allowance.pricePerBlock()));
    }

    /** The configured allowance, or empty when claiming is not configured. */
    public Optional<ClaimAllowance> allowance() {
        return Optional.ofNullable(allowance);
    }

    /** One of this player's claims, from the cache only, for a message that says where their land is. */
    public Optional<Claim> ownClaimOf(UUID player) {
        List<Claim> owned = ownedClaims(player);
        return owned.isEmpty() ? Optional.empty() : Optional.of(owned.get(0));
    }

    /**
     * Creates a claim for {@code player}, charging for the blocks outside their free allowance.
     *
     * <p>The charge runs inside the per-player create reservation and before the row is written. If the row cannot be
     * written, the charge is refunded, so a failed claim never costs Scrip. The operation ids are derived from the
     * player and the key, so a retried request cannot move money twice.
     */
    public CompletableFuture<ClaimResult> claimPlayer(UUID player, ClaimKey key) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(key, "key");
        if (allowance == null) {
            return CompletableFuture.completedFuture(ClaimResult.failure(Messages.CLAIM_NOT_CONFIGURED));
        }
        return serialized(key, () -> {
            ClaimResult refused = commonCreateChecks(key);
            if (refused != null) {
                return CompletableFuture.completedFuture(refused);
            }
            if (!reserveCreate(player)) {
                return CompletableFuture.completedFuture(ClaimResult.failure(Messages.CLAIM_CREATE_BUSY));
            }
            CompletableFuture<ClaimResult> result = chargeAndCreate(player, key);
            result.whenComplete((ignored, failure) -> releaseCreate(player));
            return result;
        });
    }

    private CompletableFuture<ClaimResult> chargeAndCreate(UUID player, ClaimKey key) {
        long price = allowance.priceOf(claimedBlocks(player), key.blockCount());
        UUID chargeId = ClaimPurchaseIds.of("charge", player, key);
        if (price <= 0) {
            return store.create(Claim.created(key, ClaimOwner.player(player), clock.instant()))
                    .thenApply(result -> result.ok()
                            ? ClaimResult.success(Messages.CLAIM_CREATED_FREE, key.blockCount())
                            : failed(result));
        }
        return billing.charge(player, chargeId, price, key.toString()).thenCompose(outcome -> switch (outcome) {
            case CHARGED -> store.create(Claim.created(key, ClaimOwner.player(player), clock.instant()))
                    .thenApply(result -> result.ok()
                            ? ClaimResult.success(Messages.CLAIM_CREATED_PAID, key.blockCount(), price)
                            : refundThenFail(player, key, price, result));
            case INSUFFICIENT_FUNDS -> CompletableFuture.completedFuture(
                    ClaimResult.failure(Messages.CLAIM_NEEDS_SCRIP, price));
            case FAILED -> CompletableFuture.completedFuture(
                    ClaimResult.failure(Messages.CLAIM_STORAGE_ERROR));
        });
    }

    private ClaimResult refundThenFail(UUID player, ClaimKey key, long price, StorageResult<Void> result) {
        billing.refund(player, ClaimPurchaseIds.of("refund", player, key), price, key.toString());
        return failed(result);
    }

    /** Creates an administrator claim at {@code key}. Administrator claims are exempt from the player allowance. */
    public CompletableFuture<ClaimResult> claimAdmin(ClaimKey key) {
        Objects.requireNonNull(key, "key");
        return serialized(key, () -> {
            ClaimResult refused = commonCreateChecks(key);
            if (refused != null) {
                return CompletableFuture.completedFuture(refused);
            }
            Claim claim = Claim.created(key, ClaimOwner.ADMIN, clock.instant());
            return store.create(claim).thenApply(ClaimService::createdAdmin);
        });
    }

    /**
     * Removes the player's own claim at {@code key}.
     *
     * <p>A claim with unpaid arrears is refused. Invoices are keyed by the chunk, not by the payer, so releasing the
     * claim would leave the debt attached to the same chunk and suspend the next player who claims it. Paying first
     * is the only order that does not move the debt onto someone else.
     */
    public CompletableFuture<ClaimResult> unclaimPlayer(UUID player, ClaimKey key) {
        return unclaim(player, key, false);
    }

    /** Removes the exact rectangle selected in a claim list, not a later plot covering the same corner. */
    public CompletableFuture<ClaimResult> unclaimExact(UUID player, ClaimKey key) {
        return unclaim(player, key, true);
    }

    private CompletableFuture<ClaimResult> unclaim(UUID player, ClaimKey key, boolean exact) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(key, "key");
        return serialized(key, () -> {
            if (!store.ready()) {
                return CompletableFuture.completedFuture(ClaimResult.failure(Messages.CLAIM_STORAGE_NOT_READY));
            }
            Claim claim = store.findCached(key).orElse(null);
            if (claim == null || (exact && !claim.key().equals(key))) {
                return CompletableFuture.completedFuture(ClaimResult.failure(Messages.CLAIM_NOT_CLAIMED));
            }
            if (!(claim.owner() instanceof ClaimOwner.Player owner) || !owner.uuid().equals(player)) {
                return CompletableFuture.completedFuture(ClaimResult.failure(Messages.CLAIM_NOT_OWNER));
            }
            OptionalLong owed = arrears.of(claim.key());
            if (owed.isPresent() && owed.getAsLong() > 0) {
                return CompletableFuture.completedFuture(
                        ClaimResult.failure(Messages.CLAIM_UNCLAIM_ARREARS, owed.getAsLong()));
            }
            return store.delete(claim.key()).thenApply(ClaimService::removed);
        });
    }

    /** Removes any claim at {@code key}. The caller must have checked the administrator permission. */
    public CompletableFuture<ClaimResult> removeAdmin(ClaimKey key) {
        Objects.requireNonNull(key, "key");
        return serialized(key, () -> {
            ClaimResult refused = commonExistingChecks(key);
            if (refused != null) {
                return CompletableFuture.completedFuture(refused);
            }
            return store.delete(key).thenApply(ClaimService::adminRemoved);
        });
    }

    /**
     * Adds permissions to one trusted player on the owner's claim.
     *
     * <p>The permissions are merged with what the player already has, so granting one scope never silently removes
     * another.
     *
     * <p>A suspended claim refuses the change (GQ-047): suspension is the tax system's hold on the claim's management,
     * so the owner has to settle the invoice before the trust list can move again.
     */
    public CompletableFuture<ClaimResult> trust(UUID owner, ClaimKey key, UUID trusted,
            Set<TrustedPermission> permissions) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(trusted, "trusted");
        Objects.requireNonNull(permissions, "permissions");
        if (permissions.isEmpty()) {
            throw new IllegalArgumentException("at least one permission is required");
        }
        return serialized(key, () -> {
            ClaimResult refused = commonExistingChecks(key);
            if (refused != null) {
                return CompletableFuture.completedFuture(refused);
            }
            Claim claim = store.findCached(key).orElseThrow();
            ClaimResult ownership = requireOwner(claim, owner);
            if (ownership != null) {
                return CompletableFuture.completedFuture(ownership);
            }
            if (suspended.test(key)) {
                return CompletableFuture.completedFuture(ClaimResult.failure(Messages.CLAIM_SUSPENDED));
            }
            if (owner.equals(trusted)) {
                return CompletableFuture.completedFuture(ClaimResult.failure(Messages.CLAIM_TRUST_SELF));
            }
            Set<TrustedPermission> existing = claim.trustedPermissions(trusted);
            Set<TrustedPermission> merged = EnumSet.noneOf(TrustedPermission.class);
            merged.addAll(existing);
            merged.addAll(permissions);
            if (merged.equals(existing)) {
                return CompletableFuture.completedFuture(ClaimResult.failure(Messages.CLAIM_TRUST_ALREADY));
            }
            Claim updated = claim.withTrust(trusted, merged);
            return store.update(updated).thenApply(result -> result.ok()
                    ? ClaimResult.success(Messages.CLAIM_TRUST_ADDED)
                    : failed(result));
        });
    }

    /** Removes one player from the owner's trusted list, with all of their permissions. */
    public CompletableFuture<ClaimResult> untrust(UUID owner, ClaimKey key, UUID trusted) {
        return untrust(owner, key, trusted, null);
    }

    /**
     * Removes some or all of one trusted player's permissions.
     *
     * <p>With {@code permissions == null} the player is removed from the trusted list entirely. With a set, only those
     * scopes are withdrawn; a player left with no scopes is removed from the list rather than kept as an empty entry,
     * so the stored trust rows always mean something. Removing a scope the player does not have changes nothing and
     * reports it. A suspended claim refuses the change for the same reason {@link #trust} does.
     */
    public CompletableFuture<ClaimResult> untrust(UUID owner, ClaimKey key, UUID trusted,
            Set<TrustedPermission> permissions) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(trusted, "trusted");
        Set<TrustedPermission> scopes = permissions == null ? null : Set.copyOf(permissions);
        if (scopes != null && scopes.isEmpty()) {
            throw new IllegalArgumentException("at least one permission is required");
        }
        return serialized(key, () -> {
            ClaimResult refused = commonExistingChecks(key);
            if (refused != null) {
                return CompletableFuture.completedFuture(refused);
            }
            Claim claim = store.findCached(key).orElseThrow();
            ClaimResult ownership = requireOwner(claim, owner);
            if (ownership != null) {
                return CompletableFuture.completedFuture(ownership);
            }
            if (suspended.test(key)) {
                return CompletableFuture.completedFuture(ClaimResult.failure(Messages.CLAIM_SUSPENDED));
            }
            Set<TrustedPermission> existing = claim.trustedPermissions(trusted);
            if (existing.isEmpty()) {
                return CompletableFuture.completedFuture(ClaimResult.failure(Messages.CLAIM_TRUST_NOT_FOUND));
            }
            Claim updated;
            if (scopes == null) {
                updated = claim.withoutTrust(trusted);
            } else {
                Set<TrustedPermission> remaining = EnumSet.noneOf(TrustedPermission.class);
                remaining.addAll(existing);
                if (!remaining.removeAll(scopes)) {
                    return CompletableFuture.completedFuture(ClaimResult.failure(Messages.CLAIM_TRUST_NOT_FOUND));
                }
                updated = remaining.isEmpty()
                        ? claim.withoutTrust(trusted)
                        : claim.withTrust(trusted, remaining);
            }
            return store.update(updated).thenApply(result -> result.ok()
                    ? ClaimResult.success(Messages.CLAIM_TRUST_REMOVED)
                    : failed(result));
        });
    }

    /** True when unpaid asset tax has suspended this claim, so its management is refused (GQ-047). */
    public boolean suspended(ClaimKey key) {
        Objects.requireNonNull(key, "key");
        return suspended.test(key);
    }

    /** True when the store is loaded, so a cache miss really means unclaimed. */
    public boolean ready() {
        return store.ready();
    }

    /** The store this service writes through, for the protection read path. */
    public ClaimStore store() {
        return store;
    }

    private ClaimResult commonCreateChecks(ClaimKey key) {
        if (!store.ready()) {
            return ClaimResult.failure(Messages.CLAIM_STORAGE_NOT_READY);
        }
        // A rectangle can overlap a stored claim without matching its key, so the check is geometry, not equality.
        for (Claim claim : store.cachedClaims()) {
            if (claim.key().overlaps(key)) {
                return ClaimResult.failure(Messages.CLAIM_CHUNK_TAKEN);
            }
        }
        return null;
    }

    private ClaimResult commonExistingChecks(ClaimKey key) {
        if (!store.ready()) {
            return ClaimResult.failure(Messages.CLAIM_STORAGE_NOT_READY);
        }
        if (store.findCached(key).isEmpty()) {
            return ClaimResult.failure(Messages.CLAIM_NOT_CLAIMED);
        }
        return null;
    }

    private static ClaimResult requireOwner(Claim claim, UUID owner) {
        if (claim.owner() instanceof ClaimOwner.Player player && player.uuid().equals(owner)) {
            return null;
        }
        return ClaimResult.failure(Messages.CLAIM_NOT_OWNER);
    }

    private boolean reserveCreate(UUID player) {
        synchronized (coordination) {
            // Two creates for one player must not both read the same claimed area and both spend it. The reservation
            // is held until the durable write and the cache activation have completed, so the second request sees the
            // area the first one committed.
            return createInFlight.add(player);
        }
    }

    private void releaseCreate(UUID player) {
        synchronized (coordination) {
            createInFlight.remove(player);
        }
    }

    /**
     * Runs one mutation of {@code key} after every mutation already queued for that key.
     *
     * <p>The gate is completed only after the action's future completes, so the next action sees the cache state
     * the previous commit produced. The tail is removed when it is still the last one, so an idle key leaves no
     * entry behind.
     */
    private CompletableFuture<ClaimResult> serialized(ClaimKey key, Supplier<CompletableFuture<ClaimResult>> action) {
        CompletableFuture<ClaimResult> result = new CompletableFuture<>();
        CompletableFuture<Void> gate = new CompletableFuture<>();
        CompletableFuture<Void> previous;
        synchronized (coordination) {
            previous = keyTails.getOrDefault(key, CompletableFuture.completedFuture(null));
            keyTails.put(key, gate);
        }
        previous.whenComplete((ignored, previousFailure) -> {
            CompletableFuture<ClaimResult> started;
            try {
                started = action.get();
            } catch (RuntimeException failure) {
                result.complete(ClaimResult.failure(Messages.CLAIM_STORAGE_ERROR));
                finish(key, gate);
                return;
            }
            started.whenComplete((value, failure) -> {
                if (failure != null) {
                    result.complete(ClaimResult.failure(Messages.CLAIM_STORAGE_ERROR));
                } else {
                    result.complete(value);
                }
                finish(key, gate);
            });
        });
        return result;
    }

    private void finish(ClaimKey key, CompletableFuture<Void> gate) {
        synchronized (coordination) {
            if (keyTails.get(key) == gate) {
                keyTails.remove(key);
            }
        }
        gate.complete(null);
    }

    private static ClaimResult createdAdmin(StorageResult<Void> result) {
        return result.ok() ? ClaimResult.success(Messages.CLAIM_ADMIN_CREATED) : failed(result);
    }

    private static ClaimResult removed(StorageResult<Void> result) {
        return result.ok() ? ClaimResult.success(Messages.CLAIM_REMOVED) : failed(result);
    }

    private static ClaimResult adminRemoved(StorageResult<Void> result) {
        return result.ok() ? ClaimResult.success(Messages.CLAIM_ADMIN_REMOVED) : failed(result);
    }

    private static ClaimResult failed(StorageResult<?> result) {
        StorageFailure failure = result.failureOrNull();
        if (failure == StorageFailure.DUPLICATE_KEY) {
            return ClaimResult.failure(Messages.CLAIM_CHUNK_TAKEN);
        }
        if (failure == StorageFailure.NOT_FOUND) {
            return ClaimResult.failure(Messages.CLAIM_NOT_CLAIMED);
        }
        if (failure == StorageFailure.CLOSED) {
            return ClaimResult.failure(Messages.CLAIM_STORAGE_UNAVAILABLE);
        }
        return ClaimResult.failure(Messages.CLAIM_STORAGE_ERROR);
    }

    /** The instant source, exposed so tests can assert that no expiry was invented. */
    Instant now() {
        return clock.instant();
    }
}
