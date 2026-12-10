package com.multivendor.marketplace.shared.persistence;

/** Builds {@code LIKE}/{@code ILIKE} patterns from user text, escaping wildcards (use with {@code escape '\'}). */
public final class SqlLike {

    private SqlLike() {
    }

    /** {@code null} for blank input, otherwise {@code %text%} with {@code %}, {@code _} and {@code \} escaped. */
    public static String contains(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String escaped = text.strip().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return "%" + escaped + "%";
    }
}
