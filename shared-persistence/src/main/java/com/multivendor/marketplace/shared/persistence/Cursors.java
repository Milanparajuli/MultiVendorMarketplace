package com.multivendor.marketplace.shared.persistence;

import com.multivendor.marketplace.shared.kernel.error.BusinessException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.UUID;

/**
 * Opaque cursors for keyset pagination over {@code (timestamp, id)} ordering. The id breaks ties between rows
 * with the same timestamp, so no row is skipped or repeated. Clients must treat cursors as opaque strings.
 */
public final class Cursors {

    private static final int MAX_CURSOR_LENGTH = 200;

    private Cursors() {
    }

    public static String encode(Instant at, UUID id) {
        String raw = at.toString() + "|" + id;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    /** Decodes a cursor from a client; {@code null} or blank means "first slice". */
    public static Position decode(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            if (cursor.length() > MAX_CURSOR_LENGTH) {
                throw new IllegalArgumentException("too long");
            }
            String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            int separator = raw.indexOf('|');
            if (separator < 0) {
                throw new IllegalArgumentException("no separator");
            }
            return new Position(Instant.parse(raw.substring(0, separator)), UUID.fromString(raw.substring(separator + 1)));
        } catch (IllegalArgumentException | DateTimeParseException ex) {
            throw BusinessException.invalidField("cursor", "INVALID_CURSOR", "is not a valid cursor");
        }
    }

    public record Position(Instant at, UUID id) {
    }
}
