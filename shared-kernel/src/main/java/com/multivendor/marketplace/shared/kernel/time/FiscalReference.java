package com.multivendor.marketplace.shared.kernel.time;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDate;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Reference numbers people read out and type: the Nepal fiscal year, then a random code, e.g. 2083-84-K7Q2M9.
 * Random so they reveal nothing about sales volume and cannot be guessed in order. The code leaves out characters
 * read alike (0/O, 1/I/L): 31^6, about 887 million per fiscal year. Tax invoices and vouchers do not use this:
 * IRD expects those numbered in sequence without gaps.
 */
public final class FiscalReference {

    private static final String LETTERS = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";
    private static final char[] ALPHABET = LETTERS.toCharArray();
    private static final int LENGTH = 6;
    private static final int ATTEMPTS = 8;
    private static final SecureRandom RANDOM = new SecureRandom();

    /** For request validation (a constant, so annotations can use it): a reference as issued, no store-part letter. */
    public static final String REGEX = "[0-9]{4}-[0-9]{2}-[" + LETTERS + "]{6}";
    public static final Pattern FORMAT = Pattern.compile("^" + REGEX + "$");

    private FiscalReference() {
    }

    /** A fresh reference for today in Nepal, drawn again while {@code taken} says it is in use. */
    public static String next(Clock clock, Predicate<String> taken) {
        String year = NepalFiscalYear.code(LocalDate.ofInstant(clock.instant(), NepalFiscalYear.NEPAL));
        for (int i = 0; i < ATTEMPTS; i++) {
            String candidate = year + "-" + code();
            if (!taken.test(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("No free reference after " + ATTEMPTS + " attempts in " + year);
    }

    private static String code() {
        char[] out = new char[LENGTH];
        for (int i = 0; i < LENGTH; i++) {
            out[i] = ALPHABET[RANDOM.nextInt(ALPHABET.length)];
        }
        return new String(out);
    }
}
