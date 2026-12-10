package com.multivendor.marketplace.shared.persistence;

import com.multivendor.marketplace.shared.kernel.api.PageResponse;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.util.List;
import java.util.function.Function;

/**
 * Offset paging parameters for MyBatis queries, built from a whitelisted {@link PageRequest} (see
 * {@link Pages#request}). Mappers must select the sort column with a fixed {@code <choose>} on
 * {@link #sortProperty()}, never by splicing it into SQL.
 */
public record QueryPage(int page, int size, String sortProperty, boolean descending) {

    public static QueryPage of(PageRequest request) {
        Sort.Order order = request.getSort().iterator().next();
        return new QueryPage(request.getPageNumber(), request.getPageSize(), order.getProperty(), order.isDescending());
    }

    public long offset() {
        return (long) page * size;
    }

    public int limit() {
        return size;
    }

    public <R, D> PageResponse<D> toResponse(List<R> rows, long total, Function<? super R, ? extends D> mapper) {
        int totalPages = size == 0 ? 0 : (int) ((total + size - 1) / size);
        return new PageResponse<>(rows.stream().<D>map(mapper).toList(), page, size, total, totalPages,
                page == 0, page + 1 >= totalPages);
    }
}
