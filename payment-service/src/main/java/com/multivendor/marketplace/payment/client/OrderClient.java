package com.multivendor.marketplace.payment.client;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** order-service's internal API (scope orders.read). */
@HttpExchange("/internal/v1/orders")
public interface OrderClient {

    @GetExchange("/{orderId}/payment-terms")
    ApiResponse<PaymentTerms> paymentTerms(@PathVariable UUID orderId);

    /**
     * The customer reported a bank transfer or QR payment: the order and its stock wait while it is verified (once
     * per order). 409 ORDER_NOT_PAYABLE or PAYMENT_DEADLINE_PASSED when it is too late. Scope orders.payment-hold.
     */
    @org.springframework.web.service.annotation.PostExchange("/{orderId}/payment-verification")
    ApiResponse<PaymentTerms> holdForVerification(@PathVariable UUID orderId);

    /**
     * @param status        the customer-facing order status (CANCELLED orders cannot be paid)
     * @param paymentMethod the method chosen at checkout
     * @param paymentDueAt  null when the order has no payment deadline
     */
    record PaymentTerms(UUID orderId, String orderNumber, UUID customerId, String status, String paymentMethod,
                        BigDecimal totalPayable, BigDecimal verifiedPaid, BigDecimal refunded, BigDecimal balanceDue,
                        Instant paymentDueAt) {
    }
}
