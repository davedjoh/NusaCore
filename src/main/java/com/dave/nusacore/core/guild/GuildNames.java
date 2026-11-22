package com.dave.nusacore.core.guild;

import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Guild name and description rules.
 *
 * <p>These are engineering bounds, not product values: they exist so a name fits one chat line and can be used as a
 * command argument without quoting. The decision log does not fix a name policy, so the rule is deliberately plain and
 * is stated here instead of being hidden in a command parser.
 *
 * <p>Names are compared case-insensitively through {@link #key}, which is what the unique index stores. Two guilds can
 * therefore never differ only by capitalisation.
 */
public final class GuildNames {
    public static final int MIN_LENGTH = 3;
    public static final int MAX_LENGTH = 24;
    public static final int MAX_DESCRIPTION_LENGTH = 120;

    private GuildNames() {
    }

    /**
     * Trims and validates a requested name.
     *
     * @return the trimmed name, or empty when it is too short, too long, or contains anything but letters, digits and
     *     underscores
     */
    public static Optional<String> normalise(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String trimmed = raw.trim();
        if (trimmed.length() < MIN_LENGTH || trimmed.length() > MAX_LENGTH) {
            return Optional.empty();
        }
        for (int index = 0; index < trimmed.length(); index++) {
            char character = trimmed.charAt(index);
            boolean allowed = character >= 'a' && character <= 'z'
                    || character >= 'A' && character <= 'Z'
                    || character >= '0' && character <= '9'
                    || character == '_';
            if (!allowed) {
                return Optional.empty();
            }
        }
        return Optional.of(trimmed);
    }

    /** The case-insensitive comparison key stored next to the name. */
    public static String key(String name) {
        return Objects.requireNonNull(name, "name").toLowerCase(Locale.ROOT);
    }

    /**
     * Trims and validates a description.
     *
     * @return the trimmed description, or empty when it is longer than {@link #MAX_DESCRIPTION_LENGTH} or contains a
     *     control character such as a newline
     */
    public static Optional<String> normaliseDescription(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String trimmed = raw.trim();
        if (trimmed.length() > MAX_DESCRIPTION_LENGTH) {
            return Optional.empty();
        }
        for (int index = 0; index < trimmed.length(); index++) {
            if (Character.isISOControl(trimmed.charAt(index))) {
                return Optional.empty();
            }
        }
        return Optional.of(trimmed);
    }
}
