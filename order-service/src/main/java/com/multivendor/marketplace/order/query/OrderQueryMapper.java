package com.multivendor.marketplace.order.query;

import com.multivendor.marketplace.shared.persistence.QueryPage;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Read-only order lists. SQL in {@code resources/mapper/OrderQueryMapper.xml}. */
@Mapper
public interface OrderQueryMapper {

    List<OrderRows.OrderSummaryRow> customerOrders(@Param("customerId") UUID customerId, @Param("afterAt") Instant afterAt,
                                                   @Param("afterId") UUID afterId, @Param("limit") int limit);

    List<OrderRows.SaleSummaryRow> vendorOrders(@Param("vendorId") UUID vendorId, @Param("status") String status,
                                                @Param("page") QueryPage page);

    /** What the store earns on one of its parts. */
    OrderRows.Earnings earnings(@Param("vendorOrderId") UUID vendorOrderId);

    long countVendorOrders(@Param("vendorId") UUID vendorId, @Param("status") String status);

    List<OrderRows.AdminOrderRow> adminOrders(@Param("f") AdminFilter filter, @Param("page") QueryPage page);

    long countAdminOrders(@Param("f") AdminFilter filter);

    /** The customer's returns, newest first; {@code orderId} optional. */
    List<OrderRows.ReturnRow> customerReturns(@Param("customerId") UUID customerId, @Param("orderId") UUID orderId);

    /** Returns for a store ({@code vendorId}) or for staff (null); status optional. */
    List<OrderRows.ReturnRow> returns(@Param("vendorId") UUID vendorId, @Param("status") String status, @Param("page") QueryPage page);

    long countReturns(@Param("vendorId") UUID vendorId, @Param("status") String status);

    /** All optional. {@code orderNumber} matches exactly (2083-84-K7Q2M9; older 2083/84-000001 or HB-1001) or the customer part of a vendor number. */
    record AdminFilter(String status, String paymentStatus, String orderNumber, UUID customerId, Instant from, Instant to) {
    }
}
