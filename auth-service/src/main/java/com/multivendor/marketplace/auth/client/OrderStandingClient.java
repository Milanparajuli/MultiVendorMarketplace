package com.multivendor.marketplace.auth.client;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

import java.util.UUID;

/** Whether a customer still has orders under way, before their account is closed. Scope {@code orders.read}. */
@HttpExchange("/internal/v1/customers")
public interface OrderStandingClient {

    @GetExchange("/{customerId}/standing")
    ApiResponse<Standing> standing(@PathVariable UUID customerId);

    /** @param openOrders orders not yet delivered or cancelled, or with a return or refund still open */
    record Standing(int openOrders) {
    }
}
