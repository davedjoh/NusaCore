package com.dave.nusacore.core.quest;

import java.util.Objects;

/**
 * What a quest counts: a kind of activity and an optional filter on its subject.
 *
 * @param kind the activity
 * @param subject a namespaced id the activity must match, or empty for any subject. For
 *     {@link QuestObjectiveKind#ADMIN} it is a free label and is never matched.
 */
public record QuestObjective(QuestObjectiveKind kind, String subject) {
    /** The longest subject accepted, enough for any resource location. */
    public static final int MAX_SUBJECT = 128;

    public QuestObjective {
        Objects.requireNonNull(kind, "kind");
        subject = subject == null ? "" : subject.trim();
        if (subject.length() > MAX_SUBJECT) {
            throw new IllegalArgumentException("objective subject exceeds " + MAX_SUBJECT);
        }
        if (!subject.isEmpty() && !isResourceLocation(subject)) {
            throw new IllegalArgumentException("objective subject must be a namespaced id, got: " + subject);
        }
    }

    /** An objective that counts any subject. */
    public static QuestObjective any(QuestObjectiveKind kind) {
        return new QuestObjective(kind, "");
    }

    /** True when this objective counts the given activity. */
    public boolean matches(QuestObjectiveKind actualKind, String actualSubject) {
        if (kind != actualKind) {
            return false;
        }
        if (subject.isEmpty()) {
            return true;
        }
        return subject.equalsIgnoreCase(actualSubject);
    }

    /** True when the objective has no subject filter. */
    public boolean anySubject() {
        return subject.isEmpty();
    }

    private static boolean isResourceLocation(String value) {
        int colon = value.indexOf(':');
        if (colon < 1 || colon == value.length() - 1) {
            return false;
        }
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            boolean allowed = character >= 'a' && character <= 'z'
                    || character >= '0' && character <= '9'
                    || character == '_' || character == '-' || character == '.' || character == '/'
                    || character == ':';
            if (!allowed) {
                return false;
            }
        }
        return true;
    }
}