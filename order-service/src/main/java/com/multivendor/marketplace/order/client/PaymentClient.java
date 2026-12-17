package com.multivendor.marketplace.order.client;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

import java.util.List;

/** payment-service's internal API (scope payment.read). */
@HttpExchange("/internal/v1/payments")
public interface PaymentClient {

    /** Names of the prepaid methods a customer can pay with now: wallets with merchant keys, transfer and QR with published details. */
    @GetExchange("/methods")
    ApiResponse<List<String>> methods();
}
