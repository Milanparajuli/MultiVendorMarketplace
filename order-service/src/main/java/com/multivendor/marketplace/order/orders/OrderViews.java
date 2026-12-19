package com.multivendor.marketplace.order.orders;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Read models of an order, built inside the transaction that loaded it. */
public final class OrderViews {

    private OrderViews() {
    }

    /**
     * The customer's view of a purchase. {@code balanceDue}: still to pay; {@code refundDue}: paid more than owed
     * (after a cancellation), to be refunded. {@code customerId} and {@code history} are filled for staff only.
     */
    public record CustomerOrderView(UUID id, String orderNumber, UUID customerId, CustomerOrderStatus status,
                                    PaymentMethod paymentMethod, PaymentStatus paymentStatus, BigDecimal goodsSubtotal,
                                    BigDecimal discountTotal, BigDecimal deliveryCharge, BigDecimal totalPayable,
                                    BigDecimal verifiedPaid, BigDecimal refunded, BigDecimal balanceDue, BigDecimal refundDue,
                                    String couponCode, ShippingAddress shippingAddress, Instant placedAt, Instant paymentDueAt,
                                    Instant paidAt, Instant cancelledAt, String cancelReason, List<VendorOrderView> vendorOrders,
                                    List<HistoryEntry> history) {

        static CustomerOrderView of(CustomerOrder o, boolean staff, List<HistoryEntry> history) {
            return new CustomerOrderView(o.getId(), o.getOrderNumber(), staff ? o.getCustomerId() : null, o.getStatus(),
                    o.getPaymentMethod(), o.getPaymentStatus(), o.getGoodsSubtotal(), o.getDiscountTotal(), o.getDeliveryCharge(),
                    o.getTotalPayable(), o.getVerifiedPaid(), o.getRefunded(), o.balanceDue(), o.refundDue(), o.getCouponCode(),
                    new ShippingAddress(o.getShipRecipient(), o.getShipPhone(), o.getShipProvince(), o.getShipDistrict(),
                            o.getShipCity(), o.getShipArea(), o.getShipLandmark()),
                    o.getPlacedAt(), o.getPaymentDueAt(), o.getPaidAt(), o.getCancelledAt(), o.getCancelReason(),
                    o.getVendorOrders().stream().map(v -> VendorOrderView.of(v, staff)).toList(), history);
        }
    }

    public record ShippingAddress(String recipientName, String phone, String province, String district, String city,
                                  String area, String landmark) {
    }

    /** One store's part. {@code cancelledBy}: CUSTOMER, VENDOR, STAFF or SYSTEM. */
    public record VendorOrderView(UUID id, String orderNumber, UUID vendorId, String vendorName, VendorOrderStatus status,
                                  BigDecimal goodsSubtotal, BigDecimal discountTotal, BigDecimal netAmount,
                                  Instant acceptanceDueAt, Instant acceptedAt, Instant dispatchedAt, Instant deliveredAt,
                                  int deliveryAttempts, String cancelledBy, String cancelReason, Instant cancelledAt,
                                  List<ItemView> items, BigDecimal deliveryCharge, BigDecimal distanceKm) {

        static VendorOrderView of(VendorOrder v, boolean withCommission) {
            return new VendorOrderView(v.getId(), v.getOrderNumber(), v.getVendorId(), v.getVendorName(), v.getStatus(),
                    v.getGoodsSubtotal(), v.getDiscountTotal(), v.netAmount(), v.getAcceptanceDueAt(), v.getAcceptedAt(),
                    v.getDispatchedAt(), v.getDeliveredAt(), v.getDeliveryAttempts(), v.getCancelledBy(), v.getCancelReason(),
                    v.getCancelledAt(), v.getItems().stream().map(i -> ItemView.of(i, withCommission)).toList(),
                    v.getDeliveryCharge(), v.getDistanceKm());
        }
    }

    /** {@code commissionRateBps} (frozen at checkout) is shown to the vendor and staff only. */
    public record ItemView(UUID variantId, UUID productId, String sku, String productTitle, String variantName, String imageUrl,
                           BigDecimal unitPrice, int quantity, BigDecimal lineTotal, BigDecimal discountShare,
                           BigDecimal netAmount, Integer commissionRateBps, int returnWindowDays, Instant returnWindowEndsAt) {

        static ItemView of(OrderItem i, boolean withCommission) {
            return new ItemView(i.getVariantId(), i.getProductId(), i.getSku(), i.getProductTitle(), i.getVariantName(),
                    i.getImageUrl(), i.getUnitPrice(), i.getQuantity(), i.getLineTotal(), i.getDiscountShare(), i.getNetAmount(),
                    withCommission ? i.getCommissionRateBps() : null, i.getReturnWindowDays(), i.getReturnWindowEndsAt());
        }
    }

    /**
     * A vendor's part as the vendor sees it: no customer contact details (the marketplace's courier collects from
     * the store). {@code readyToShip}: accepted and, for prepaid orders, fully paid. {@code earningGoods} and
     * {@code commission}: what the store is paid on, before marketplace coupons and less received returns.
     */
    public record SaleView(UUID id, String orderNumber, String customerOrderNumber, VendorOrderStatus status,
                           PaymentMethod paymentMethod, boolean readyToShip, boolean awaitingPayment, BigDecimal goodsSubtotal,
                           BigDecimal discountTotal,
                           BigDecimal netAmount, Instant placedAt, Instant acceptanceDueAt, Instant acceptedAt,
                           Instant dispatchedAt, Instant deliveredAt, String cancelledBy, String cancelReason, List<ItemView> items,
                           BigDecimal earningGoods, BigDecimal commission) {

        static SaleView of(VendorOrder v, com.multivendor.marketplace.order.query.OrderRows.Earnings earned) {
            CustomerOrder o = v.getCustomerOrder();
            return new SaleView(v.getId(), v.getOrderNumber(), o.getOrderNumber(), v.getStatus(), o.getPaymentMethod(),
                    v.getStatus() == VendorOrderStatus.ACCEPTED && o.readyToShip(),
                    v.getStatus() == VendorOrderStatus.AWAITING_ACCEPTANCE && !o.readyToShip(), v.getGoodsSubtotal(), v.getDiscountTotal(),
                    v.netAmount(), o.getPlacedAt(), v.getAcceptanceDueAt(), v.getAcceptedAt(), v.getDispatchedAt(),
                    v.getDeliveredAt(), v.getCancelledBy(), v.getCancelReason(),
                    v.getItems().stream().map(i -> ItemView.of(i, true)).toList(),
                    earned.goods(), earned.commission());
        }
    }

    /** {@code vendorOrderNumber} is null for changes of the customer order as a whole. */
    public record HistoryEntry(String vendorOrderNumber, String fromStatus, String toStatus, String actor, String reason,
                               Instant at) {
    }

    /** What payment-service needs to accept a payment claim or a refund. */
    public record PaymentTerms(UUID orderId, String orderNumber, UUID customerId, CustomerOrderStatus status,
                               PaymentMethod paymentMethod, BigDecimal totalPayable, BigDecimal verifiedPaid,
                               BigDecimal refunded, BigDecimal balanceDue, java.time.Instant paymentDueAt) {
    }
}
