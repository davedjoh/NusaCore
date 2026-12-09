package com.dave.nusacore.core.quest;

import java.util.Objects;

/**
 * The quest tracker shown on the sidebar.
 *
 * <p>The server picks a few quests and sends only what the sidebar draws: a title, a count, a target and two flags.
 * The selection is a pure function so a test can pin the rule without a database or a client.
 *
 * <p>Ordering is deliberate: a daily quest first because its progress expires at midnight UTC, then a contract the
 * player took, then ordinary quests. Within a group the nearest to completion comes first. A quest that is already
 * complete is not tracked at all: the sidebar is for what to do next, not for a finished list.
 */
public final class QuestTracker {
    /** Most quests one sidebar shows. Three rows keep the panel shorter than the inventory HUD. */
    public static final int MAX_TRACKED = 3;

    private QuestTracker() {
    }

    /** One row's worth of state, already reduced to primitives the wire can carry. */
    public record Tracked(String title, long progress, long target, QuestObjectiveKind kind, boolean daily,
            boolean guild, boolean contract) {
        public Tracked {
            Objects.requireNonNull(title, "title");
            Objects.requireNonNull(kind, "kind");
            if (target < 1) throw new IllegalArgumentException("a tracked quest needs a target");
            if (progress < 0) throw new IllegalArgumentException("negative quest progress");
        }

        /** Progress as a percentage, capped at 100. */
        public int percent() {
            return (int) Math.min(100L, progress * 100L / target);
        }
    }

    /** A quest and the owner progress already resolved for it. */
    public record Candidate(QuestDefinition definition, long progress, boolean guild, boolean contract) {
        public Candidate {
            Objects.requireNonNull(definition, "definition");
            if (progress < 0) throw new IllegalArgumentException("negative quest progress");
        }
    }

    /** Picks the rows the sidebar shows, in priority order. */
    public static java.util.List<Tracked> select(java.util.List<Candidate> candidates, int limit) {
        int capped = Math.max(0, Math.min(limit, MAX_TRACKED));
        return candidates.stream()
                .filter(candidate -> candidate.progress() < candidate.definition().target())
                .sorted((first, second) -> {
                    int priority = Integer.compare(priority(first), priority(second));
                    if (priority != 0) return priority;
                    int byPercent = Integer.compare(percent(second), percent(first));
                    if (byPercent != 0) return byPercent;
                    return first.definition().title().compareToIgnoreCase(second.definition().title());
                })
                .limit(capped)
                .map(candidate -> new Tracked(candidate.definition().title(),
                        Math.min(candidate.progress(), candidate.definition().target()),
                        candidate.definition().target(), candidate.definition().objective().kind(),
                        candidate.definition().daily(), candidate.guild(), candidate.contract()))
                .toList();
    }

    /** 0 for a daily quest, 1 for a held contract, 2 for everything else. */
    private static int priority(Candidate candidate) {
        if (candidate.definition().daily()) return 0;
        return candidate.contract() ? 1 : 2;
    }

    private static int percent(Candidate candidate) {
        if (candidate.definition().target() < 1) return 0;
        return (int) Math.min(100L, candidate.progress() * 100L / candidate.definition().target());
    }
}