package com.multivendor.marketplace.catalog.query;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns what a customer typed into safe search terms: lower case, letters and digits only (Devanagari included),
 * at most eight words. The prefix query matches words being typed ("lapt" finds "laptop").
 */
public final class SearchText {

    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{M}\\p{N}]+");
    private static final int MAX_WORDS = 8;

    private SearchText() {
    }

    /** The text for similarity matching, or null when nothing searchable was typed. */
    public static String text(String q) {
        String prefix = prefixQuery(q);
        return prefix == null ? null : String.join(" ", words(q));
    }

    /** e.g. "red lapt" -> "red:* & lapt:*", for to_tsquery; null when there is nothing to search for. */
    public static String prefixQuery(String q) {
        java.util.List<String> words = words(q);
        return words.isEmpty() ? null : String.join(" & ", words.stream().map(w -> w + ":*").toList());
    }

    private static java.util.List<String> words(String q) {
        java.util.List<String> words = new java.util.ArrayList<>();
        if (q == null) {
            return words;
        }
        Matcher m = WORD.matcher(q.toLowerCase(Locale.ROOT));
        while (m.find() && words.size() < MAX_WORDS) {
            words.add(m.group());
        }
        return words;
    }
}
