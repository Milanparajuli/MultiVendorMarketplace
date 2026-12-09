package com.multivendor.marketplace.order.web;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.order.orders.OrderService;
import com.multivendor.marketplace.order.orders.OrderViews.PaymentTerms;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Order facts other services need. Not routed by the gateway. */
@RestController
@RequestMapping("/internal/v1/orders")
@RequiredArgsConstructor
public class InternalOrderController {

    private final OrderService orders;
    private final com.multivendor.marketplace.order.orders.PaymentVerificationHold hold;

    /** Who owns the order, what is payable and what is already verified, for payment-service. Scope orders.read. */
    @GetMapping("/{orderId}/payment-terms")
    @PreAuthorize("hasAuthority('SCOPE_orders.read')")
    public ApiResponse<PaymentTerms> paymentTerms(@PathVariable UUID orderId) {
        return ApiResponse.ok(orders.paymentTerms(orderId), "Order loaded.");
    }

    /**
     * A customer reported a bank transfer or QR payment: the order and its stock wait {@code ORDER_VERIFICATION_WINDOW}
     * for staff to verify it. Once per order, never shortens the deadline; idempotent. 409 ORDER_NOT_PAYABLE or
     * PAYMENT_DEADLINE_PASSED when it is too late. Scope orders.payment-hold.
     */
    @PostMapping("/{orderId}/payment-verification")
    @PreAuthorize("hasAuthority('SCOPE_orders.payment-hold')")
    public ApiResponse<PaymentTerms> holdForVerification(@PathVariable UUID orderId) {
        return ApiResponse.ok(hold.hold(orderId), "Order held while the payment is verified.");
    }
}
