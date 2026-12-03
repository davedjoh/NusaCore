package com.dave.nusacore.core.identity;

import java.security.SecureRandom;
import java.util.Locale;
import java.util.Objects;

/**
 * The shape of a NusaID, and the alphabet it is drawn from.
 *
 * <p>A NusaID is meant to be read aloud, typed from a screenshot and copied between players, so the alphabet leaves out
 * every character that is commonly mistaken for another: no {@code O} against {@code 0}, no {@code I} or {@code L}
 * against {@code 1}, no {@code U} against {@code V}. The result is Crockford-style base32 — 32 symbols, five bits each.
 *
 * <p>The printed form is {@code NUSA-XXXX-XXXX}: eight random symbols, or 40 bits. That is deliberately far more than
 * a player database needs; the number is chosen so that guessing one is not a strategy even if the server grows to
 * millions of identities. The dashes are decoration and are stripped before comparison, so a player who types the id
 * without them, in the wrong case, or with a stray space still matches.
 */
public final class NusaIds {
    /** Thirty-two symbols with no visually ambiguous pairs. Order matters: it is how a bit pattern becomes text. */
    public static final String ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";

    /** How many random symbols an id carries, beyond the fixed prefix. */
    public static final int SYMBOLS = 8;

    /** The prefix every id starts with, so a bare NusaID is recognisable in chat and in a log. */
    public static final String PREFIX = "NUSA";

    /** Length of the canonical printed form: prefix, two dashes, and eight symbols. */
    public static final int PRINTED_LENGTH = PREFIX.length() + 1 + 4 + 1 + 4;

    private static final SecureRandom RANDOM = new SecureRandom();

    private NusaIds() {
    }

    /** A fresh id, drawn from {@link SecureRandom}. */
    public static String generate() {
        StringBuilder symbols = new StringBuilder(SYMBOLS);
        for (int index = 0; index < SYMBOLS; index++) {
            symbols.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return format(symbols.toString());
    }

    /**
     * The canonical printed form of a run of symbols: upper case, grouped four by four, with the prefix.
     *
     * @throws IllegalArgumentException when the symbols are not {@link #SYMBOLS} characters of the alphabet
     */
    public static String format(String symbols) {
        String normalised = normalise(symbols);
        if (normalised.length() != SYMBOLS) {
            throw new IllegalArgumentException("a NusaID carries exactly " + SYMBOLS + " symbols, not "
                    + normalised.length());
        }
        StringBuilder printed = new StringBuilder(PRINTED_LENGTH).append(PREFIX);
        for (int index = 0; index < SYMBOLS; index += 4) {
            printed.append('-').append(normalised, index, index + 4);
        }
        return printed.toString();
    }

    /**
     * Strips the decoration a player might add: case, dashes, spaces, and the prefix itself.
     *
     * <p>This is what makes a typed id forgiving. It does <em>not</em> repair an ambiguous character: a typed
     * {@code O} stays a failure rather than silently becoming a {@code 0}, because guessing one symbol would make two
     * different ids collide.
     */
    public static String normalise(String typed) {
        Objects.requireNonNull(typed, "typed");
        String upper = typed.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        if (upper.startsWith(PREFIX)) {
            upper = upper.substring(PREFIX.length());
        }
        return upper;
    }

    /** True when the text is a well-formed id after normalisation. */
    public static boolean isValid(String typed) {
        if (typed == null) return false;
        String normalised = normalise(typed);
        if (normalised.length() != SYMBOLS) return false;
        for (int index = 0; index < normalised.length(); index++) {
            if (ALPHABET.indexOf(normalised.charAt(index)) < 0) return false;
        }
        return true;
    }

    /**
     * The comparison key for storage and lookup: the normalised symbols, or the canonical printed form.
     *
     * <p>The database stores the printed form so a row is readable in a manual query; every lookup goes through this
     * so a player typing {@code nusa-xxxx-xxxx} finds the same row as one typing the canonical text.
     */
    public static String canonical(String typed) {
        return format(normalise(typed));
    }
}
