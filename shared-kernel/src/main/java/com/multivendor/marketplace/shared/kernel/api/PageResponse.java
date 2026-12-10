package com.multivendor.marketplace.shared.kernel.api;

import java.util.List;

/**
 * A page of results, carried inside {@link ApiResponse#data()} so the envelope keeps one shape.
 */
public record PageResponse<T>(
        List<T> content,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean first,
        boolean last) {

    public PageResponse {
        content = List.copyOf(content);
    }
}
