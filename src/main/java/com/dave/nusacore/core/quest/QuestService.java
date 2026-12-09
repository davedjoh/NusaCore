package com.dave.nusacore.core.quest;

import com.dave.nusacore.core.storage.StorageFailure;
import com.dave.nusacore.core.storage.StorageResult;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Quest rules over a durable repository, with a committed in-memory view.
 *
 * <p>The view is a single immutable {@link QuestState}. A write is applied by the repository and the resulting state
 * replaces the field, so a reader on the game thread either sees the state before a change or the state after it,
 * never a mixture. Reads never touch storage.
 *
 * <p>Readiness follows the same rule as guilds and claims: before the initial load finishes, and whenever storage
 * could not be opened or read, every read reports unknown and every write is refused. "No quests" is only a fact once
 * the load has succeeded.
 *
 * <p>Every request is decided by the repository inside its write transaction, so this class does not pre-check the
 * rules. Its only job is readiness, ordering, and publishing the new state.
 */
public final class QuestService {
    private final QuestRepository repository;
    private final Set<CompletableFuture<?>> accepted = ConcurrentHashMap.newKeySet();
    private final Object stateLock = new Object();
    private volatile QuestState state = QuestState.empty();
    private volatile boolean ready;
    private volatile boolean unavailable;
    private boolean closed;

    public QuestService(QuestRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository");
    }

    /** Loads every quest. Completes after the view is usable. */
    public CompletableFuture<StorageResult<QuestRepository.QuestSnapshot>> load() {
        CompletableFuture<StorageResult<QuestRepository.QuestSnapshot>> future = new CompletableFuture<>();
        CompletableFuture<StorageResult<QuestRepository.QuestSnapshot>> repositoryLoad;
        synchronized (stateLock) {
            if (closed) return failed("quest service is closed");
            if (unavailable) return failed("quest storage is unavailable");
            accepted.add(future);
            try {
                repositoryLoad = repository.loadAll();
            } catch (RuntimeException failure) {
                accepted.remove(future);
                markUnavailable();
                future.complete(StorageResult.failure(StorageFailure.FAILURE, failure.toString()));
                return future;
            }
        }
        try {
            repositoryLoad.whenComplete((result, failure) -> {
                synchronized (stateLock) {
                    if (closed || !accepted.remove(future)) return;
                    if (failure != null) {
                        markUnavailable();
                        future.complete(StorageResult.failure(StorageFailure.FAILURE, failure.toString()));
                        return;
                    }
                    if (!result.ok()) {
                        markUnavailable();
                        future.complete(result);
                        return;
                    }
                    if (!result.valueOrNull().complete()) {
                        markUnavailable();
                        future.complete(StorageResult.failure(StorageFailure.CORRUPT_ROW,
                                "quest snapshot contains unreadable rows"));
                        return;
                    }
                    state = result.valueOrNull().state();
                    unavailable = false;
                    ready = true;
                    future.complete(result);
                }
            });
        } catch (RuntimeException failure) {
            synchronized (stateLock) {
                accepted.remove(future);
                markUnavailable();
            }
            future.complete(StorageResult.failure(StorageFailure.FAILURE, failure.toString()));
        }
        return future;
    }

    /** True when the quest view is loaded and writable. */
    public boolean ready() {
        return ready && !unavailable && !closed;
    }

    /** True when storage failed for this session. */
    public boolean unavailable() {
        return unavailable;
    }

    /** Every definition, from the cache only. */
    public List<QuestDefinition> definitions() {
        return ready() ? state.definitions() : List.of();
    }

    /** Every definition of one scope, from the cache only. */
    public List<QuestDefinition> definitions(QuestScope scope) {
        Objects.requireNonNull(scope, "scope");
        return ready() ? state.definitions(scope) : List.of();
    }

    /** A definition by id, from the cache only. */
    public Optional<QuestDefinition> definition(UUID id) {
        Objects.requireNonNull(id, "id");
        return ready() ? state.definition(id) : Optional.empty();
    }

    /** Every player contract, oldest first; callers skip the ones already taken. */
    public List<QuestDefinition> contracts() {
        return ready() ? state.contracts() : List.of();
    }

    /**
     * The few quests the sidebar should show for one player.
     *
     * <p>Guild quests resolve against the player's guild, personal quests against the player, and a contract against
     * its taker. A completed quest is left out; the selection and ordering rule live in {@link QuestTracker}.
     */
    public List<QuestTracker.Tracked> tracked(UUID player, UUID guildId, java.time.Instant now, int limit) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(now, "now");
        if (!ready()) return List.of();
        List<QuestTracker.Candidate> candidates = new java.util.ArrayList<>();
        for (QuestDefinition definition : state.definitions()) {
            if (!definition.active()) continue;
            UUID owner;
            if (definition.guildScope()) {
                if (guildId == null) continue;
                owner = guildId;
            } else {
                owner = player;
            }
            QuestProgress progress = state.progress(definition.id(), owner, definition.cycleAt(now));
            if (progress.completedAt() != null) continue;
            candidates.add(new QuestTracker.Candidate(definition, progress.progress(), definition.guildScope(),
                    false));
        }
        for (QuestDefinition contract : state.contracts()) {
            if (!contract.active() || !player.equals(contract.takenBy())) continue;
            QuestProgress progress = state.progress(contract.id(), player, contract.cycleAt(now));
            if (progress.completedAt() != null) continue;
            candidates.add(new QuestTracker.Candidate(contract, progress.progress(), false, true));
        }
        return QuestTracker.select(candidates, limit);
    }

    /** One owner's progress on one quest, from the cache only. */
    public QuestProgress progress(UUID questId, UUID ownerId) {
        return progress(questId, ownerId, 1);
    }

    /** One owner's progress in one cycle, from the cache only. */
    public QuestProgress progress(UUID questId, UUID ownerId, int cycle) {
        Objects.requireNonNull(questId, "questId");
        Objects.requireNonNull(ownerId, "ownerId");
        return ready() ? state.progress(questId, ownerId, cycle) : QuestProgress.empty(questId, ownerId, cycle);
    }

    /** A player's PP, from the cache only. */
    public long playerPoints(UUID player) {
        Objects.requireNonNull(player, "player");
        return ready() ? state.playerPoints(player) : 0L;
    }

    /** A guild's GP, from the cache only. */
    public long guildPoints(UUID guildId) {
        Objects.requireNonNull(guildId, "guildId");
        return ready() ? state.guildPoints(guildId) : 0L;
    }

    /** How much one player contributed to one guild quest, from the cache only. */
    public long contribution(UUID questId, UUID guildId, UUID player) {
        Objects.requireNonNull(questId, "questId");
        Objects.requireNonNull(guildId, "guildId");
        Objects.requireNonNull(player, "player");
        return ready() ? state.contribution(questId, guildId, player) : 0L;
    }

    /** Decides and applies one request. The answer is produced only after the durable commit. */
    public CompletableFuture<QuestResult> apply(QuestRequest request) {
        Objects.requireNonNull(request, "request");
        synchronized (stateLock) {
            if (closed || !ready || unavailable) {
                return CompletableFuture.completedFuture(
                        QuestResult.of(QuestResult.Status.NOT_READY, unavailable ? "unavailable" : "loading"));
            }
        }
        CompletableFuture<QuestResult> future = new CompletableFuture<>();
        CompletableFuture<StorageResult<QuestRepository.QuestApplyResult>> repositoryApply;
        try {
            repositoryApply = repository.apply(request);
        } catch (RuntimeException failure) {
            return CompletableFuture.completedFuture(QuestResult.of(QuestResult.Status.STORAGE_ERROR));
        }
        try {
            repositoryApply.whenComplete((result, failure) -> {
                if (failure != null || result == null || result.failed()) {
                    future.complete(QuestResult.of(QuestResult.Status.STORAGE_ERROR));
                    return;
                }
                QuestRepository.QuestApplyResult applied = result.valueOrNull();
                synchronized (stateLock) {
                    if (!closed) {
                        state = applied.state();
                    }
                }
                future.complete(applied.result());
            });
        } catch (RuntimeException failure) {
            future.complete(QuestResult.of(QuestResult.Status.STORAGE_ERROR));
        }
        return future;
    }

    /** Undelivered item rewards for one player, oldest first. */
    public CompletableFuture<StorageResult<List<QuestRepository.PendingItem>>> pendingItems(UUID player) {
        Objects.requireNonNull(player, "player");
        if (!ready()) {
            return CompletableFuture.completedFuture(
                    StorageResult.failure(StorageFailure.NOT_READY, "quest service is not ready"));
        }
        return repository.pendingItems(player);
    }

    /** Marks item rewards as delivered. */
    public CompletableFuture<StorageResult<Integer>> markDelivered(List<Long> ids, java.time.Instant at) {
        Objects.requireNonNull(ids, "ids");
        Objects.requireNonNull(at, "at");
        if (!ready()) {
            return CompletableFuture.completedFuture(
                    StorageResult.failure(StorageFailure.NOT_READY, "quest service is not ready"));
        }
        return repository.markDelivered(ids, at);
    }

    /** Marks storage unusable for this session. */
    public void markUnavailable() {
        synchronized (stateLock) {
            if (closed) return;
            unavailable = true;
            ready = false;
            state = QuestState.empty();
        }
    }

    /** Closes the repository and makes every later answer unavailable. */
    public void close() {
        synchronized (stateLock) {
            if (closed) return;
            closed = true;
            ready = false;
            unavailable = true;
            state = QuestState.empty();
            for (CompletableFuture<?> future : accepted) {
                completeClosed(future);
            }
            accepted.clear();
        }
        repository.close();
    }

    /** Completes a pending load as closed, whatever its value type. */
    private static void completeClosed(CompletableFuture<?> future) {
        @SuppressWarnings("unchecked")
        CompletableFuture<Object> target = (CompletableFuture<Object>) future;
        target.complete(StorageResult.failure(StorageFailure.CLOSED, "quest service closed"));
    }

    private static <T> CompletableFuture<StorageResult<T>> failed(String detail) {
        return CompletableFuture.completedFuture(StorageResult.failure(StorageFailure.CLOSED, detail));
    }
}
