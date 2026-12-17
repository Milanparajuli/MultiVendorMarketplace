package com.multivendor.marketplace.payment.web;

import com.multivendor.marketplace.payment.attempt.PaymentService;
import com.multivendor.marketplace.payment.manual.Instructions;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.stream.Stream;

/** What order-service checks before it takes an order to be paid in advance. */
@Hidden
@RestController
@RequestMapping("/internal/v1/payments")
public class InternalPaymentMethodController {

    private final PaymentService online;
    private final Instructions instructions;

    InternalPaymentMethodController(PaymentService online, Instructions instructions) {
        this.online = online;
        this.instructions = instructions;
    }

    /** The prepaid methods open now. Scope payment.read. */
    @GetMapping("/methods")
    @PreAuthorize("hasAuthority('SCOPE_payment.read')")
    public ApiResponse<List<String>> methods() {
        List<String> open = Stream.concat(
                online.methods().stream().filter(PaymentService.Method::available).map(m -> m.provider().name()),
                instructions.offered().stream().map(i -> i.getMethod().name())).toList();
        return ApiResponse.ok(open, "Payment methods loaded.");
    }
}
