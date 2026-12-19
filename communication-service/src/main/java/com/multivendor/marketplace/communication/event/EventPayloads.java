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
    record OrderPlaced(UUID orderId, String orderNumber, UUID customerId, BigDecimal totalPayable, String paymentMethod, List<StorePart> vendorOrders) {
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

    record BackInStock(UUID productId, String slug, String title, String variant, UUID variantId, java.util.List<UUID> customerIds) {
    }

    record QuestionAsked(UUID questionId, UUID productId, UUID vendorId, String slug, String title, String question) {
    }

    record QuestionAnswered(UUID questionId, UUID productId, UUID customerId, String slug, String title) {
    }

    record CartAbandoned(UUID customerId, int items, java.math.BigDecimal subtotal, java.time.Instant cartChangedAt) {
    }

    /** order.daily-limit */
    record DailyLimit(long used, long limit) {
    }

    /** inventory.low-stock */
    record LowStock(UUID variantId, UUID vendorId, String sku, int available, int threshold) {
    }

    /** order.return-decided; {@code status}: APPROVED or REJECTED */
    record ReadyForStores(String orderNumber, List<StorePart> vendorOrders) {
    }

    record ReturnDecided(UUID returnId, UUID orderId, String orderNumber, UUID customerId, UUID vendorId, String vendorName, String status,
                         String note) {
    }

    /** payment.refunded (customerId is set from this change on) */
    record Refunded(UUID id, UUID orderId, String orderNumber, UUID customerId, String channel, BigDecimal amount) {
    }

    /** payment.verification-overdue: a bank transfer, QR or cash payment recorded over a day ago and not decided */
    record VerificationOverdue(UUID paymentId, UUID orderId, String orderNumber, String method, BigDecimal amount) {
    }

    /** finance.statement-approved */
    record StatementApproved(UUID statementId, String settlementNumber, UUID vendorId, BigDecimal commission, BigDecimal vat) {
    }

    /** finance.payout-recorded */
    record PayoutRecorded(UUID payoutId, UUID statementId, UUID vendorId, BigDecimal gross, BigDecimal tds, BigDecimal net, String method,
                          String reference) {
    }

    /** finance.payout-failed */
    record PayoutFailed(UUID payoutId, UUID vendorId, BigDecimal net, String reason) {
    }

    /** auth.password-changed; {@code how}: RESET or CHANGED */
    record PasswordChanged(UUID userId, String how) {
    }
}
