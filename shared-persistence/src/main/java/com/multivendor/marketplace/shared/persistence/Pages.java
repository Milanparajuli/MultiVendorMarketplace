package com.multivendor.marketplace.shared.persistence;

import com.multivendor.marketplace.shared.kernel.api.PageResponse;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.util.Set;
import java.util.function.Function;

/** Paging helpers. Sorting is restricted to a whitelist so clients cannot sort by arbitrary or internal columns. */
public final class Pages {

    public static final int MAX_PAGE_SIZE = 100;

    private Pages() {
    }

    /**
     * @param page      zero-based page number
     * @param size      page size, 1..{@value #MAX_PAGE_SIZE}
     * @param sort      e.g. {@code createdAt,desc}; {@code null} for the default
     * @param allowed   properties that may be sorted on
     * @param fallback  sort used when none is given
     */
    public static PageRequest request(int page, int size, String sort, Set<String> allowed, Sort fallback) {
        if (page < 0) {
            throw BusinessException.invalidField("page", "Min", "must be 0 or greater");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw BusinessException.invalidField("size", "Range", "must be between 1 and " + MAX_PAGE_SIZE);
        }
        return PageRequest.of(page, size, parseSort(sort, allowed, fallback));
    }

    public static <E, D> PageResponse<D> toResponse(Page<E> page, Function<? super E, ? extends D> mapper) {
        return new PageResponse<>(page.getContent().stream().<D>map(mapper).toList(), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages(), page.isFirst(), page.isLast());
    }

    private static Sort parseSort(String sort, Set<String> allowed, Sort fallback) {
        if (sort == null || sort.isBlank()) {
            return fallback;
        }
        String[] parts = sort.split(",", -1);
        String property = parts[0].trim();
        if (!allowed.contains(property) || parts.length > 2) {
            throw BusinessException.invalidField("sort", "INVALID_SORT", "can sort by " + String.join(", ", allowed));
        }
        Sort.Direction direction = Sort.Direction.ASC;
        if (parts.length == 2) {
            direction = Sort.Direction.fromOptionalString(parts[1].trim())
                    .orElseThrow(() -> BusinessException.invalidField("sort", "INVALID_SORT", "direction must be asc or desc"));
        }
        return Sort.by(direction, property);
    }
}
