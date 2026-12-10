package com.multivendor.marketplace.vendor.query;

import com.multivendor.marketplace.shared.kernel.api.CursorPage;
import com.multivendor.marketplace.shared.kernel.api.PageResponse;
import com.multivendor.marketplace.shared.persistence.Cursors;
import com.multivendor.marketplace.shared.persistence.QueryPage;
import com.multivendor.marketplace.shared.persistence.SqlLike;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.vendor.domain.VendorStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.function.Function;

/** Read side for vendor listings (MyBatis). */
@Service
@RequiredArgsConstructor
public class VendorQueryService {

    private final VendorQueryMapper mapper;

    @Transactional(readOnly = true)
    public <D> PageResponse<D> searchVendors(String query, VendorStatus status, QueryPage page,
                                             Function<VendorRows.VendorSummaryRow, D> toDto) {
        String pattern = SqlLike.contains(query);
        return page.toResponse(mapper.searchVendors(pattern, status, page), mapper.countVendors(pattern, status), toDto);
    }

    /** Public store directory, newest first, keyset-paginated. */
    @Transactional(readOnly = true)
    public <D> CursorPage<D> listStores(String query, String cursor, int size, Function<VendorRows.StoreRow, D> toDto) {
        Cursors.Position after = Cursors.decode(cursor);
        // Fetch one extra row to learn whether another slice exists without counting.
        List<VendorRows.StoreRow> rows = mapper.listStores(SqlLike.contains(query),
                after == null ? null : after.at(), after == null ? null : after.id(), size + 1);
        boolean hasMore = rows.size() > size;
        List<VendorRows.StoreRow> slice = hasMore ? rows.subList(0, size) : rows;
        String next = hasMore ? Cursors.encode(slice.getLast().createdAt(), slice.getLast().id()) : null;
        return new CursorPage<>(slice.stream().map(toDto).toList(), next, hasMore);
    }

    @Transactional(readOnly = true)
    public List<VendorRows.MembershipRow> myMemberships() {
        return mapper.findMemberships(CurrentUser.require().id());
    }
}
