package com.multivendor.marketplace.order.query;

import com.multivendor.marketplace.shared.kernel.api.CursorPage;
import com.multivendor.marketplace.shared.kernel.api.PageResponse;
import com.multivendor.marketplace.shared.persistence.Cursors;
import com.multivendor.marketplace.shared.persistence.QueryPage;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;
import java.util.function.Function;

@Service
@RequiredArgsConstructor
public class OrderQueryService {

    private final OrderQueryMapper mapper;

    /** Newest first, keyset-paginated. */
    @Transactional(readOnly = true)
    public CursorPage<OrderRows.OrderSummaryRow> customerOrders(UUID customerId, String cursor, int size) {
        Cursors.Position after = Cursors.decode(cursor);
        List<OrderRows.OrderSummaryRow> rows = mapper.customerOrders(customerId, after == null ? null : after.at(),
                after == null ? null : after.id(), size + 1);
        boolean hasMore = rows.size() > size;
        List<OrderRows.OrderSummaryRow> slice = hasMore ? rows.subList(0, size) : rows;
        return new CursorPage<>(slice, hasMore ? Cursors.encode(slice.getLast().placedAt(), slice.getLast().id()) : null, hasMore);
    }

    @Transactional(readOnly = true)
    public PageResponse<OrderRows.SaleSummaryRow> vendorOrders(UUID vendorId, String status, QueryPage page) {
        return page.toResponse(mapper.vendorOrders(vendorId, status, page), mapper.countVendorOrders(vendorId, status), Function.identity());
    }

    @Transactional(readOnly = true)
    public java.util.List<OrderRows.ReturnRow> customerReturns(UUID customerId, UUID orderId) {
        return mapper.customerReturns(customerId, orderId);
    }

    /** {@code vendorId} null: every store's returns, for staff. */
    public PageResponse<OrderRows.ReturnRow> returns(UUID vendorId, String status, QueryPage page) {
        return page.toResponse(mapper.returns(vendorId, status, page), mapper.countReturns(vendorId, status), Function.identity());
    }

    public PageResponse<OrderRows.AdminOrderRow> adminOrders(OrderQueryMapper.AdminFilter filter, QueryPage page) {
        return page.toResponse(mapper.adminOrders(filter, page), mapper.countAdminOrders(filter), Function.identity());
    }
}
