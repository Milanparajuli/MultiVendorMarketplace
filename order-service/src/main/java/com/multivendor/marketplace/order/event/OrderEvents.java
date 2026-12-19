package com.multivendor.marketplace.order.event;

import com.multivendor.marketplace.shared.persistence.event.OutboxPublisher;
import com.multivendor.marketplace.order.orders.CustomerOrder;
import com.multivendor.marketplace.order.orders.OrderItem;
import com.multivendor.marketplace.order.orders.VendorOrder;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Events order-service publishes. Stock effects after checkout (confirm, release, dispatch) go to inventory this
 * way, from the same transaction as the order change, so stock can never disagree with the order for long and a
 * failed delivery is retried.
 */
@Component
public class OrderEvents {

    public static final String PLACED = "order.placed";
    /** For communication-service: remind the customer of the cart they left. */
    public static final String CART_ABANDONED = "order.cart-abandoned";
    public static final String PAYMENT_COMPLETED = "order.payment-completed";
    public static final String STOCK_RELEASED = "order.stock-released";
    public static final String VENDOR_ORDER_DISPATCHED = "order.vendor-order-dispatched";
    public static final String VENDOR_ORDER_DELIVERED = "order.vendor-order-delivered";
    /** For finance and accounting: returned units arrived back, with the money each party gives back. */
    public static final String RETURN_RECEIVED = "order.return-received";
    /** For payment-service: the marketplace holds more of the customer's money than the order now costs. */
    public static final String REFUND_DUE = "order.refund-due";
    /** For communication-service: a prepaid order is paid, so its stores can accept it now. */
    public static final String READY_FOR_STORES = "order.ready-for-stores";
    /** For communication-service: the store approved or rejected a customer's return request. */
    public static final String RETURN_DECIDED = "order.return-decided";
    /** For communication-service: every change of a store's part the customer or the store should hear about. */
    public static final String VENDOR_ORDER_STATUS_CHANGED = "order.vendor-order-status-changed";

    /** For communication-service: the marketplace has used most or all of today's orders. */
    public static final String DAILY_LIMIT = "order.daily-limit";

    private final OutboxPublisher outbox;

    public OrderEvents(OutboxPublisher outbox) {
        this.outbox = outbox;
    }

    public void dailyLimit(long used, long limit) {
        outbox.publish(DAILY_LIMIT, UUID.randomUUID(), new DailyLimit(used, limit));
    }

    public record DailyLimit(long used, long limit) {
    }

    public void placed(CustomerOrder order) {
        outbox.publish(PLACED, order.getId(), new OrderPlaced(order.getId(), order.getOrderNumber(), order.getCustomerId(),
                order.getTotalPayable(), order.getPaymentMethod().name(), order.getPlacedAt(),
                order.getVendorOrders().stream().map(p -> new StorePart(p.getId(), p.getVendorId(), p.getVendorName(),
                        p.getOrderNumber(), p.getGoodsSubtotal(), commission(p))).toList()));
    }

    /**
     * @param by     who ended the part (CUSTOMER, VENDOR, STAFF, SYSTEM), or null for progress (accepted, dispatched, ...)
     * @param reason why it ended or a delivery failed, or null
     */
    public void vendorOrderStatusChanged(VendorOrder part, String by, String reason) {
        CustomerOrder order = part.getCustomerOrder();
        outbox.publish(VENDOR_ORDER_STATUS_CHANGED, part.getId(), new VendorOrderStatusChanged(order.getId(), order.getOrderNumber(),
                order.getCustomerId(), part.getId(), part.getVendorId(), part.getVendorName(), part.getStatus().name(), by, reason));
    }

    /** Says what the order costs now; payment-service works out what is still to be sent back. */
    public void refundDue(CustomerOrder order, String reason) {
        if (order.refundDue().signum() > 0) {
            outbox.publish(REFUND_DUE, order.getId(), new RefundDue(order.getId(), order.getTotalPayable(), reason));
        }
    }

    public record RefundDue(UUID orderId, BigDecimal totalPayable, String reason) {
    }

    public void readyForStores(CustomerOrder order, List<VendorOrder> parts) {
        if (!parts.isEmpty()) {
            outbox.publish(READY_FOR_STORES, order.getId(), new ReadyForStores(order.getOrderNumber(),
                    parts.stream().map(p -> new ReadyPart(p.getId(), p.getVendorId())).toList()));
        }
    }

    public record ReadyForStores(String orderNumber, List<ReadyPart> vendorOrders) {
    }

    public record ReadyPart(UUID vendorOrderId, UUID vendorId) {
    }

    /** Fully paid: the stock hold must no longer expire. */
    public void paymentCompleted(CustomerOrder order) {
        outbox.publish(PAYMENT_COMPLETED, order.getId(), new StockReference(order.getOrderNumber(), List.of()));
    }

    /** Stock held for these variants goes back on sale; empty means all of the order's lines. */
    public void stockReleased(CustomerOrder order, Set<UUID> variantIds, String reason) {
        outbox.publish(STOCK_RELEASED, order.getId(), new StockReleased(order.getOrderNumber(), List.copyOf(variantIds), reason));
    }

    /** Checkout failed after stock was held: release the whole hold. */
    public void checkoutAbandoned(String reference) {
        outbox.publish(STOCK_RELEASED, reference, new StockReleased(reference, List.of(), "Checkout did not complete."));
    }

    public void dispatched(VendorOrder vendorOrder) {
        outbox.publish(VENDOR_ORDER_DISPATCHED, vendorOrder.getId(),
                new StockReference(vendorOrder.getCustomerOrder().getOrderNumber(), List.copyOf(vendorOrder.variantIds())));
    }

    /**
     * Starts the return window; finance counts the store's earnings from here and accounting books the sale's
     * split (guide 10.6, 13.3). {@code deliveryCharge} is the whole order's: accounting books it once per order.
     */
    public void delivered(VendorOrder vendorOrder) {
        CustomerOrder order = vendorOrder.getCustomerOrder();
        outbox.publish(VENDOR_ORDER_DELIVERED, vendorOrder.getId(), new VendorOrderDelivered(vendorOrder.getId(),
                vendorOrder.getOrderNumber(), vendorOrder.getVendorId(), vendorOrder.getDeliveredAt(), order.getCustomerId(),
                reviewerName(order.getShipRecipient()),
                vendorOrder.getItems().stream().map(OrderItem::getProductId).distinct().toList(),
                order.getId(), order.getOrderNumber(), vendorOrder.getVendorName(), order.getPaymentMethod().name(),
                order.getDeliveryCharge(), order.getShipRecipient(), shipAddress(order),
                vendorOrder.getItems().stream().map(i -> new MoneyLine(i.getId(), i.getVariantId(), i.getSku(),
                        i.getProductTitle() + " (" + i.getVariantName() + ")", i.getQuantity(), i.getUnitPrice(), i.getLineTotal(),
                        i.getDiscountShare(), i.getNetAmount(), i.getCommissionRateBps(), i.commission(), i.getReturnWindowEndsAt())).toList()));
    }

    /**
     * Returned units arrived back. {@code goodsAmount} is their price, {@code refundAmount} what the customer paid
     * for them (the difference is the marketplace's coupon share), {@code commissionAmount} the commission to
     * reverse; all add up exactly to the line's amounts once every unit is back.
     */
    public void returnReceived(ReturnReceived event) {
        outbox.publish(RETURN_RECEIVED, event.returnId(), event);
    }

    public void returnDecided(ReturnDecided event) {
        outbox.publish(RETURN_DECIDED, event.returnId(), event);
    }

    private static BigDecimal commission(VendorOrder part) {
        return part.getItems().stream().map(OrderItem::commission).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static String shipAddress(CustomerOrder o) {
        return java.util.stream.Stream.of(o.getShipArea(), o.getShipCity(), o.getShipDistrict(), o.getShipProvince())
                .filter(s -> s != null && !s.isBlank()).collect(java.util.stream.Collectors.joining(", "));
    }

    /** "Sita Kumari Sharma" becomes "Sita S.": enough to sign a review without publishing a full name. */
    static String reviewerName(String recipient) {
        String[] parts = recipient == null ? new String[0] : recipient.strip().split("\\s+");
        if (parts.length == 0 || parts[0].isEmpty()) {
            return "Customer";
        }
        String first = parts[0].length() > 40 ? parts[0].substring(0, 40) : parts[0];
        return parts.length == 1 ? first : first + " " + parts[parts.length - 1].substring(0, 1).toUpperCase() + ".";
    }

    public record OrderPlaced(UUID orderId, String orderNumber, UUID customerId, BigDecimal totalPayable, String paymentMethod,
                              Instant placedAt, List<StorePart> vendorOrders) {
    }

    /** goodsSubtotal and commission: what finance shows the store as pending until delivery. */
    public record StorePart(UUID vendorOrderId, UUID vendorId, String vendorName, String vendorOrderNumber, BigDecimal goodsSubtotal,
                            BigDecimal commission) {
    }

    public record VendorOrderStatusChanged(UUID orderId, String orderNumber, UUID customerId, UUID vendorOrderId, UUID vendorId,
                                           String vendorName, String status, String by, String reason) {
    }

    /** @param reference the inventory reservation reference: the customer order number */
    public record StockReference(String reference, List<UUID> variantIds) {
    }

    public record StockReleased(String reference, List<UUID> variantIds, String reason) {
    }

    /** customerId, reviewerName and productIds: for catalog-service, which lets the customer review those products. */
    public record VendorOrderDelivered(UUID vendorOrderId, String orderNumber, UUID vendorId, Instant deliveredAt, UUID customerId,
                                       String reviewerName, List<UUID> productIds, UUID customerOrderId, String customerOrderNumber,
                                       String vendorName, String paymentMethod, BigDecimal deliveryCharge, String buyerName,
                                       String buyerAddress, List<MoneyLine> lines) {
    }

    /**
     * One delivered line: lineTotal = unitPrice × quantity; netAmount = lineTotal − discountShare (what the customer
     * paid); commission = lineTotal × rate, excluding VAT.
     */
    public record MoneyLine(UUID orderItemId, UUID variantId, String sku, String description, int quantity, BigDecimal unitPrice,
                            BigDecimal lineTotal, BigDecimal discountShare, BigDecimal netAmount, int commissionRateBps,
                            BigDecimal commission, Instant returnWindowEndsAt) {
    }

    /** status: APPROVED or REJECTED; note: the store's reason when rejecting. */
    public record ReturnDecided(UUID returnId, UUID orderId, String orderNumber, UUID customerId, UUID vendorId, String vendorName,
                                String status, String note) {
    }

    public record ReturnReceived(UUID returnId, UUID customerOrderId, String customerOrderNumber, UUID vendorOrderId,
                                 String vendorOrderNumber, UUID vendorId, UUID orderItemId, UUID variantId, String sku, int quantity,
                                 BigDecimal goodsAmount, BigDecimal refundAmount, BigDecimal commissionAmount, int commissionRateBps,
                                 String reason, boolean resaleable, Instant receivedAt) {
    }

    public void cartAbandoned(CartAbandoned e) {
        outbox.publish(CART_ABANDONED, e.customerId(), e);
    }

    public record CartAbandoned(UUID customerId, int items, java.math.BigDecimal subtotal, java.time.Instant cartChangedAt) {
    }
}
