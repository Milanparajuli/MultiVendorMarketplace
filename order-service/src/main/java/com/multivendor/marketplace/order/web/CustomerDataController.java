package com.multivendor.marketplace.order.web;

import com.multivendor.marketplace.order.customer.CustomerData;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

/** A customer's own data, and whether they can close their account. */
@RestController
@RequiredArgsConstructor
public class CustomerDataController {

    private final CustomerData data;

    /** Addresses, orders with their items, and returns: the orders part of "download my data". Signed-in customer. */
    @GetMapping("/api/v1/orders/my-data")
    public ApiResponse<Map<String, Object>> export() {
        return ApiResponse.ok(data.export(CurrentUser.require().id()), "Your order data.");
    }

    /** For auth-service before an account is closed: orders, returns or refunds still under way. Scope orders.read. */
    @GetMapping("/internal/v1/customers/{customerId}/standing")
    @PreAuthorize("hasAuthority('SCOPE_orders.read')")
    public ApiResponse<Standing> standing(@PathVariable UUID customerId) {
        return ApiResponse.ok(new Standing(data.openOrders(customerId)), "Standing loaded.");
    }

    public record Standing(int openOrders) {
    }
}
