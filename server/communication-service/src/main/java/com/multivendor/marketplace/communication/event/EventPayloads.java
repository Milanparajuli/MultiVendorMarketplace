package com.multivendor.marketplace.communication.event;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** The parts of other services' events this service reads (unknown fields are ignored). */
final class EventPayloads {

    private EventPayloads() {
    }

    record StorePart(UUID vendorOrderId, UUID vendorId, String vendorName) {
    }

    /** order.placed */
    record OrderPlaced(UUID orderId, String orderNumber, UUID customerId, BigDecimal totalPayable, List<StorePart> vendorOrders) {
    }

    /** order.vendor-order-status-changed; {@code by}: CUSTOMER, VENDOR, STAFF or SYSTEM (for ends) */
    record VendorOrderStatusChanged(UUID orderId, String orderNumber, UUID customerId, UUID vendorOrderId, UUID vendorId,
                                    String vendorName, String status, String by, String reason) {
    }

    /** payment.manual-payment-decided; {@code status}: VERIFIED or REJECTED */
    record ManualPaymentDecided(UUID paymentId, UUID orderId, String orderNumber, UUID customerId, BigDecimal amount, String status,
                                String reason) {
    }

    /** vendor.status-changed */
    record VendorStatusChanged(UUID vendorId, UUID ownerUserId, String displayName, String from, String to, String reason) {
    }

    /** catalog.product-reviewed; {@code decision}: APPROVED, REJECTED or REMOVED */
    record ProductReviewed(UUID productId, UUID vendorId, String title, String decision, String reason) {
    }

    /** inventory.low-stock */
    record LowStock(UUID variantId, UUID vendorId, String sku, int available, int threshold) {
    }

    /** auth.password-changed; {@code how}: RESET or CHANGED */
    record PasswordChanged(UUID userId, String how) {
    }
}
