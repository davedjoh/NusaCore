package com.dave.nusacore.core.identity;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Durable storage for {@link PlayerIdentity}.
 *
 * <p>Every method answers with a future: the identity is touched on join, which is the server thread, and no read or
 * write here may block it. The implementation owns its own executor.
 */
public interface PlayerIdentityRepository {

    /** Resolves the live identity for a UUID, if one has ever been recorded. */
    CompletableFuture<Optional<PlayerIdentity>> find(UUID playerUuid);

    /** Resolves an identity by its printed id, after normalisation. */
    CompletableFuture<Optional<PlayerIdentity>> findById(String nusaid);

    /**
     * The active identities seen most recently, most recent first.
     *
     * <p>This exists for the player picker: the menu has to name the people a player may invite or trust without
     * asking the server thread to touch the disk. A revoked identity is left out, because it can no longer act.
     */
    CompletableFuture<List<PlayerIdentity>> recent(int limit);

    /**
     * Records that a player connected: creates the identity if this UUID is new, otherwise updates the last-seen
     * times and the recorded name.
     *
     * <p>Idempotent for one join. Two simultaneous joins for the same UUID must produce one identity, which is why the
     * write is a single transaction rather than a read followed by an insert.
     *
     * @param candidate the id to use if a new identity has to be created
     */
    CompletableFuture<Optional<PlayerIdentity>> touch(UUID playerUuid, String name, Instant at, String candidate);

    /**
     * Detaches a UUID from every identity and attaches it to {@code target}, in one transaction.
     *
     * <p>This is the "I renamed and my things disappeared" repair, and the "an impostor has my id" repair: the same
     * operation. The target identity keeps its history; the source, if it ends up with no UUID, is left in place so
     * an administrator can still read what happened to it.
     *
     * @return the target identity after the move, or empty when the target does not exist
     */
    CompletableFuture<Optional<PlayerIdentity>> relink(UUID playerUuid, String target, Instant at);

    /**
     * Marks an identity revoked. The rows are kept so an administrator can still answer "who was this", and the
     * UUID stops resolving to it.
     */
    CompletableFuture<Boolean> revoke(String nusaid, Instant at);
}
