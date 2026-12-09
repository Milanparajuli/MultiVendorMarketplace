package com.multivendor.marketplace.shared.kernel.api;

import java.util.List;

/**
 * A slice of a large, ordered result, carried inside {@link ApiResponse#data()}. Use it instead of
 * {@link PageResponse} for high-volume lists: it seeks from the last row seen (keyset pagination) instead of
 * skipping rows with OFFSET and counting the whole table, so every page costs the same however deep it is.
 *
 * @param content    the items of this slice
 * @param nextCursor pass as {@code cursor} to get the next slice; {@code null} when there is none
 * @param hasMore    whether another slice exists
 */
public record CursorPage<T>(List<T> content, String nextCursor, boolean hasMore) {

    public CursorPage {
        content = List.copyOf(content);
    }
}
