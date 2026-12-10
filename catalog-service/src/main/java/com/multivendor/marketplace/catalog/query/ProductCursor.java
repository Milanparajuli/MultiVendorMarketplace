package com.multivendor.marketplace.catalog.query;

import com.multivendor.marketplace.shared.kernel.error.BusinessException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Opaque position in the shop window: the sort it belongs to, the last row's sort key and id. A cursor from one
 * sort order is refused for another, and anything that does not parse is a validation error, never a 500.
 */
public record ProductCursor(String sort, Instant at, BigDecimal price, UUID id) {

    public static final String NEWEST = "newest";
    public static final String PRICE_ASC = "price_asc";
    public static final String PRICE_DESC = "price_desc";

    private static final Pattern SHAPE = Pattern.compile("^(newest|price_asc|price_desc)\\|[0-9TZ:.\\-]{1,40}\\|[0-9a-f-]{36}$");

    public static String encode(String sort, CatalogRows.ProductCardRow last) {
        String key = NEWEST.equals(sort) ? last.publishedAt().toString() : last.minPrice().toPlainString();
        String raw = sort + "|" + key + "|" + last.id();
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    public static ProductCursor decode(String cursor, String sort) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            if (!SHAPE.matcher(raw).matches()) {
                throw invalid();
            }
            String[] parts = raw.split("\\|");
            if (!parts[0].equals(sort)) {
                throw invalid();
            }
            UUID id = UUID.fromString(parts[2]);
            return NEWEST.equals(sort)
                    ? new ProductCursor(sort, Instant.parse(parts[1]), null, id)
                    : new ProductCursor(sort, null, new BigDecimal(parts[1]), id);
        } catch (IllegalArgumentException | java.time.format.DateTimeParseException ex) {
            throw invalid();
        }
    }

    private static BusinessException invalid() {
        return BusinessException.invalidField("cursor", "INVALID_CURSOR", "is not a valid cursor for this sort order");
    }
}
