package com.dave.nusacore.core.quest;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * An immutable snapshot of every quest definition, every owner's progress, the PP and GP balances, and the per-quest
 * contribution ledger.
 *
 * <p>The service replaces this wholesale after a durable write, the same way the guild and claim caches do. A reader
 * on the game thread therefore always sees a complete state.
 *
 * <p>Contributions are keyed by quest, guild, and player because that is exactly the grain GQ-033 and GQ-030 need:
 * eligibility and the share are both computed from one quest's contributions, never from a lifetime total.
 */
public final class QuestState {
    private final Map<UUID, QuestDefinition> definitions;
    private final Map<OwnerKey, QuestProgress> progress;
    private final Map<UUID, Long> playerPoints;
    private final Map<UUID, Long> guildPoints;
    private final Map<ContributionKey, Long> contributions;

    private QuestState(Map<UUID, QuestDefinition> definitions, Map<OwnerKey, QuestProgress> progress,
            Map<UUID, Long> playerPoints, Map<UUID, Long> guildPoints,
            Map<ContributionKey, Long> contributions) {
        this.definitions = Map.copyOf(definitions);
        this.progress = Map.copyOf(progress);
        this.playerPoints = Map.copyOf(playerPoints);
        this.guildPoints = Map.copyOf(guildPoints);
        this.contributions = Map.copyOf(contributions);
    }

    /** Nothing defined, nothing counted. */
    public static QuestState empty() {
        return new QuestState(Map.of(), Map.of(), Map.of(), Map.of(), Map.of());
    }

    /** A state built from persisted rows. */
    public static QuestState of(Collection<QuestDefinition> definitions, Collection<QuestProgress> progress,
            Map<UUID, Long> playerPoints, Map<UUID, Long> guildPoints, Map<ContributionKey, Long> contributions) {
        Map<UUID, QuestDefinition> byId = new HashMap<>();
        for (QuestDefinition definition : definitions) {
            byId.put(definition.id(), definition);
        }
        Map<OwnerKey, QuestProgress> byOwner = new HashMap<>();
        for (QuestProgress entry : progress) {
            byOwner.put(new OwnerKey(entry.questId(), entry.ownerId(), entry.cycle()), entry);
        }
        return new QuestState(byId, byOwner, playerPoints, guildPoints, contributions);
    }

    /** Every definition, sorted by title. Contracts are listed by {@link #contracts()} instead. */
    public List<QuestDefinition> definitions() {
        return definitions.values().stream()
                .filter(definition -> !definition.contract())
                .sorted((first, second) -> first.title().compareToIgnoreCase(second.title()))
                .toList();
    }

    /** Every player contract, oldest first; the board reads this and skips the ones already taken. */
    public List<QuestDefinition> contracts() {
        return definitions.values().stream()
                .filter(QuestDefinition::contract)
                .sorted((first, second) -> {
                    int byCreated = first.createdAt().compareTo(second.createdAt());
                    return byCreated != 0 ? byCreated : first.title().compareToIgnoreCase(second.title());
                })
                .toList();
    }

    /** Every definition of one scope, sorted by title. */
    public List<QuestDefinition> definitions(QuestScope scope) {
        return definitions().stream().filter(definition -> definition.scope() == scope).toList();
    }

    /** A definition by id. */
    public Optional<QuestDefinition> definition(UUID id) {
        return Optional.ofNullable(definitions.get(Objects.requireNonNull(id, "id")));
    }

    /** The progress of one owner on one quest in one cycle. */
    public QuestProgress progress(UUID questId, UUID ownerId, int cycle) {
        return progress.getOrDefault(new OwnerKey(questId, ownerId, cycle),
                QuestProgress.empty(questId, ownerId, cycle));
    }

    /** The progress of one owner on a quest that has no daily reset. */
    public QuestProgress progress(UUID questId, UUID ownerId) {
        return progress(questId, ownerId, 1);
    }

    /** A player's PP. */
    public long playerPoints(UUID player) {
        return playerPoints.getOrDefault(Objects.requireNonNull(player, "player"), 0L);
    }

    /** A guild's GP. */
    public long guildPoints(UUID guildId) {
        return guildPoints.getOrDefault(Objects.requireNonNull(guildId, "guildId"), 0L);
    }

    /** How much one player contributed to one guild quest. */
    public long contribution(UUID questId, UUID guildId, UUID player) {
        return contributions.getOrDefault(new ContributionKey(questId, guildId, player), 0L);
    }

    /** Every contribution recorded for one guild quest, in a stable order. */
    public Map<UUID, Long> contributionsFor(UUID questId, UUID guildId) {
        Map<UUID, Long> result = new LinkedHashMap<>();
        contributions.forEach((key, amount) -> {
            if (key.questId().equals(questId) && key.guildId().equals(guildId)) {
                result.put(key.player(), amount);
            }
        });
        return Collections.unmodifiableMap(result);
    }

    /** Every definition whose objective counts this activity. */
    public List<QuestDefinition> matching(QuestObjectiveKind kind, String subject) {
        return definitions.values().stream()
                .filter(QuestDefinition::active)
                .filter(definition -> !definition.contract())
                .filter(definition -> definition.objective().matches(kind, subject))
                .sorted((first, second) -> first.id().compareTo(second.id()))
                .toList();
    }

    /**
     * The contracts one player currently holds whose objective counts this activity.
     *
     * <p>Only the taker's own actions count. A contract on the board belongs to nobody, and the publisher's work never
     * advances the job they are paying for.
     */
    public List<QuestDefinition> matchingContracts(QuestObjectiveKind kind, String subject, UUID taker) {
        Objects.requireNonNull(taker, "taker");
        return definitions.values().stream()
                .filter(QuestDefinition::active)
                .filter(definition -> definition.taken() && taker.equals(definition.takenBy()))
                .filter(definition -> definition.objective().matches(kind, subject))
                .sorted((first, second) -> first.id().compareTo(second.id()))
                .toList();
    }

    /** This state with one definition added or replaced. */
    public QuestState withDefinition(QuestDefinition definition) {
        Map<UUID, QuestDefinition> next = new HashMap<>(definitions);
        next.put(definition.id(), definition);
        return new QuestState(next, progress, playerPoints, guildPoints, contributions);
    }

    /** This state without one definition and without its progress and contributions. */
    public QuestState withoutDefinition(UUID questId) {
        Objects.requireNonNull(questId, "questId");
        if (!definitions.containsKey(questId)) {
            return this;
        }
        Map<UUID, QuestDefinition> nextDefinitions = new HashMap<>(definitions);
        nextDefinitions.remove(questId);
        Map<OwnerKey, QuestProgress> nextProgress = new HashMap<>(progress);
        nextProgress.keySet().removeIf(key -> key.questId().equals(questId));
        Map<ContributionKey, Long> nextContributions = new HashMap<>(contributions);
        nextContributions.keySet().removeIf(key -> key.questId().equals(questId));
        return new QuestState(nextDefinitions, nextProgress, playerPoints, guildPoints, nextContributions);
    }

    /** This state with one owner's progress replaced. */
    public QuestState withProgress(QuestProgress entry) {
        Map<OwnerKey, QuestProgress> next = new HashMap<>(progress);
        next.put(new OwnerKey(entry.questId(), entry.ownerId(), entry.cycle()), entry);
        return new QuestState(definitions, next, playerPoints, guildPoints, contributions);
    }

    /** This state with PP added to one player. */
    public QuestState withPlayerPoints(UUID player, long total) {
        Map<UUID, Long> next = new HashMap<>(playerPoints);
        next.put(player, total);
        return new QuestState(definitions, progress, next, guildPoints, contributions);
    }

    /** This state with GP added to one guild. */
    public QuestState withGuildPoints(UUID guildId, long total) {
        Map<UUID, Long> next = new HashMap<>(guildPoints);
        next.put(guildId, total);
        return new QuestState(definitions, progress, playerPoints, next, contributions);
    }

    /** This state with one contribution replaced. */
    public QuestState withContribution(UUID questId, UUID guildId, UUID player, long amount) {
        Map<ContributionKey, Long> next = new HashMap<>(contributions);
        next.put(new ContributionKey(questId, guildId, player), amount);
        return new QuestState(definitions, progress, playerPoints, guildPoints, next);
    }

    /** The key that identifies one owner's progress on one quest in one cycle. */
    public record OwnerKey(UUID questId, UUID ownerId, int cycle) {
        public OwnerKey {
            Objects.requireNonNull(questId, "questId");
            Objects.requireNonNull(ownerId, "ownerId");
            if (cycle < 1) throw new IllegalArgumentException("cycle must be at least 1");
        }
    }

    /** The key that identifies one player's contribution to one guild quest. */
    public record ContributionKey(UUID questId, UUID guildId, UUID player) {
        public ContributionKey {
            Objects.requireNonNull(questId, "questId");
            Objects.requireNonNull(guildId, "guildId");
            Objects.requireNonNull(player, "player");
        }
    }
}