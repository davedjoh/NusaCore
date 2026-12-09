package com.dave.nusacore.core.identity;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

/**
 * The identity rules, independent of storage.
 *
 * <p>The service exists rather than the repository being called directly because two decisions belong above the
 * database: what happens when a name changes, and what a revoked identity means. Both are testable without SQLite,
 * and both are the parts an administrator actually asks about.
 *
 * <p>The rule this holds: <strong>a rename never changes an identity</strong>. With {@code online-mode=false} the
 * server derives a UUID from the username, so a renamed player connects as a new UUID. The identity therefore follows
 * the UUID it can verify, and a rename shows up as a new link plus a new name history entry. A truly new player is
 * created only when the connecting UUID has never been seen.
 */
public final class PlayerIdentityService {
    /** The longest display name accepted, matching the account name limit. */
    public static final int MAX_NAME = 32;

    /** How many recent identities the picker may ask for at once. */
    public static final int MAX_RECENT = 64;

    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_.]{1," + MAX_NAME + "}");

    private final PlayerIdentityRepository repository;
    private final java.util.function.Supplier<String> generator;

    public PlayerIdentityService(PlayerIdentityRepository repository) {
        this(repository, NusaIds::generate);
    }

    /** Test seam: a server that must produce a predictable id supplies its own generator. */
    PlayerIdentityService(PlayerIdentityRepository repository, java.util.function.Supplier<String> generator) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.generator = Objects.requireNonNull(generator, "generator");
    }

    /** True when a name can be recorded. Rejects the characters Minecraft does not allow. */
    public static boolean validName(String name) {
        return name != null && NAME.matcher(name).matches();
    }

    /** The identity currently attached to a UUID, or empty for a player the server has never seen. */
    public CompletableFuture<Optional<PlayerIdentity>> of(UUID playerUuid) {
        return repository.find(Objects.requireNonNull(playerUuid, "playerUuid"));
    }

    /** Looks an identity up by typed id, which may be in any case and with or without dashes. */
    public CompletableFuture<Optional<PlayerIdentity>> byId(String typed) {
        if (!NusaIds.isValid(typed)) return CompletableFuture.completedFuture(Optional.empty());
        return repository.findById(NusaIds.canonical(typed));
    }

    /**
     * The active identities seen most recently, at most {@code limit} of them.
     *
     * <p>The picker offers these names, so the limit is clamped rather than trusted: the menu has one packet to spend
     * and a list nobody asked for is not worth a bigger one.
     */
    public CompletableFuture<java.util.List<PlayerIdentity>> recent(int limit) {
        int capped = Math.max(1, Math.min(MAX_RECENT, limit));
        return repository.recent(capped);
    }

    /**
     * Records a connection and returns the identity behind it.
     *
     * <p>A name that the account system would reject is dropped rather than stored: the identity still resolves, and
     * the last good name stays. That keeps a malformed login from writing junk into the name history.
     */
    public CompletableFuture<Optional<PlayerIdentity>> onJoin(UUID playerUuid, String name, Instant at) {
        Objects.requireNonNull(playerUuid, "playerUuid");
        Objects.requireNonNull(at, "at");
        String safeName = validName(name) ? name : null;
        return repository.touch(playerUuid, safeName, at, generator.get());
    }

    /**
     * Moves a UUID to another identity.
     *
     * <p>This is the administrator repair for a rename or an impostor. It moves the <em>account link</em> only: the
     * money, claims and guild rows are keyed by UUID and therefore stay where they are. That is stated plainly in
     * {@code docs/nusaid.md}; moving assets is a separate, deliberate operation.
     *
     * @return the target identity after the move, or empty when the typed id does not exist or is not valid
     */
    public CompletableFuture<Optional<PlayerIdentity>> relink(UUID playerUuid, String typed, Instant at) {
        Objects.requireNonNull(playerUuid, "playerUuid");
        Objects.requireNonNull(at, "at");
        if (!NusaIds.isValid(typed)) return CompletableFuture.completedFuture(Optional.empty());
        return repository.relink(playerUuid, NusaIds.canonical(typed), at);
    }

    /**
     * Revokes an identity so its UUID stops resolving to it. The history is kept.
     *
     * <p>Revoking detaches the links as well as stamping the row. The schema enforces one identity per UUID, so a
     * revoked row that kept its link would block the player from ever getting a new identity — the opposite of what a
     * revoke is for.
     */
    public CompletableFuture<Boolean> revoke(String typed, Instant at) {
        Objects.requireNonNull(at, "at");
        if (!NusaIds.isValid(typed)) return CompletableFuture.completedFuture(false);
        return repository.revoke(NusaIds.canonical(typed), at);
    }
}
