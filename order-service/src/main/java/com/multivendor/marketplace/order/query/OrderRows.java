package com.multivendor.marketplace.order.query;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public final class OrderRows {

    private OrderRows() {
    }

    /** A customer order in a list. {@code storeCount}: how many stores it was split into. */
    public record OrderSummaryRow(UUID id, String orderNumber, String status, String paymentStatus, String paymentMethod,
                                  BigDecimal totalPayable, int itemCount, int storeCount, String imageUrl, Instant placedAt) {
    }

    /** A customer order in the staff list. */
    public record AdminOrderRow(UUID id, String orderNumber, UUID customerId, String status, String paymentStatus,
                                String paymentMethod, BigDecimal totalPayable, BigDecimal verifiedPaid, BigDecimal refunded,
                                int storeCount, Instant placedAt, Instant paymentDueAt) {
    }

    /** A vendor order in the vendor's list. {@code readyToShip}: accepted and, if prepaid, fully paid. */
    public record SaleSummaryRow(UUID id, String orderNumber, String customerOrderNumber, String status, String paymentMethod,
                                 boolean readyToShip, boolean awaitingPayment, BigDecimal netAmount, int itemCount, Instant placedAt,
                                 Instant acceptanceDueAt, BigDecimal sellerAmount) {
    }

    /** A store part's goods and commission as the store is paid: before marketplace coupons, less received returns. */
    public record Earnings(BigDecimal goods, BigDecimal commission) {
    }

    /** A return request with the item it is for. {@code refundAmount}: the paid amount for these units. */
    public record ReturnRow(UUID id, UUID customerOrderId, String customerOrderNumber, UUID vendorOrderId, String vendorOrderNumber,
                            UUID vendorId, String vendorName, UUID variantId, UUID productId, String sku, String productTitle,
                            String variantName, String imageUrl, int quantity, java.math.BigDecimal refundAmount, String reason,
                            String details, String status, String decisionNote, Boolean resaleable, java.time.Instant requestedAt,
                            java.time.Instant decidedAt, java.time.Instant receivedAt) {
    }
}
