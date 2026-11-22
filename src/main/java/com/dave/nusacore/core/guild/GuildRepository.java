package com.dave.nusacore.core.guild;

import com.dave.nusacore.core.storage.StorageResult;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Durable guild boundary. SQL implementations stay behind this interface. */
public interface GuildRepository extends AutoCloseable {

    /** Reads every guild, member, and pending invite. */
    CompletableFuture<StorageResult<GuildSnapshot>> loadAll();

    /**
     * Decides and applies one request.
     *
     * <p>The decision is made inside the write transaction against the state that is about to change, so a caller
     * cannot act on a stale snapshot. A paid request and its ledger entry commit together or not at all.
     */
    CompletableFuture<StorageResult<GuildApplyResult>> apply(GuildRequest request);

    @Override
    void close();

    /**
     * One loaded world.
     *
     * @param state the guilds, members, and invites
     * @param unreadableRows rows that could not be read as guild data; any entry makes the snapshot incomplete, which
     *     the service treats as unavailable rather than as an empty world
     */
    record GuildSnapshot(GuildState state, List<String> unreadableRows) {
        public GuildSnapshot {
            state = java.util.Objects.requireNonNull(state, "state");
            unreadableRows = List.copyOf(unreadableRows);
        }

        public boolean complete() {
            return unreadableRows.isEmpty();
        }
    }

    /**
     * The answer and the state after it.
     *
     * @param result what to report
     * @param state the committed view after the request; unchanged when the request was refused
     */
    record GuildApplyResult(GuildResult result, GuildState state) {
        public GuildApplyResult {
            result = java.util.Objects.requireNonNull(result, "result");
            state = java.util.Objects.requireNonNull(state, "state");
        }
    }
}
