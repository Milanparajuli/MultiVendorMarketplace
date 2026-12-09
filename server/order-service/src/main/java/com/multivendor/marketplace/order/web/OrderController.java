package com.multivendor.marketplace.order.web;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.api.CursorPage;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.order.checkout.CheckoutService;
import com.multivendor.marketplace.order.orders.OrderService;
import com.multivendor.marketplace.order.orders.OrderViews.CustomerOrderView;
import com.multivendor.marketplace.order.query.OrderQueryService;
import com.multivendor.marketplace.order.query.OrderRows.OrderSummaryRow;
import com.multivendor.marketplace.order.web.dto.OrderDtos.PlaceOrderRequest;
import com.multivendor.marketplace.order.web.dto.OrderDtos.ReasonRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** The signed-in customer's orders. */
@Validated
@RestController
@RequestMapping("/api/v1/orders")
@RequiredArgsConstructor
public class OrderController {

    private final CheckoutService checkout;
    private final OrderService orders;
    private final OrderQueryService queries;

    /**
     * Place an order from your cart (guide 6.6): one order for you, split into one part per store. Stock is held at
     * once. Prepaid orders must be fully paid by paymentDueAt or they are cancelled. Returns 201, or 200 with the
     * existing order when the same checkoutId was already placed. PRICE_CHANGED: preview again and confirm the new total.
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseEntity<ApiResponse<CustomerOrderView>> place(@Valid @RequestBody PlaceOrderRequest body) {
        var placed = checkout.place(body.checkoutId(), body.addressId(), body.couponCode(), body.paymentMethod(), body.expectedTotal());
        CustomerOrderView view = orders.mine(placed.orderId());
        return placed.created()
                ? ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(view, "Order placed."))
                : ResponseEntity.ok(ApiResponse.ok(view, "Order already placed."));
    }

    /** Your orders, newest first. Cursor-paginated. */
    @GetMapping
    public ApiResponse<CursorPage<OrderSummaryRow>> list(@RequestParam(required = false) @Size(max = 200) String cursor,
                                                         @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        return ApiResponse.ok(queries.customerOrders(CurrentUser.require().id(), cursor, size), "Orders loaded.");
    }

    /** One of your orders: amounts, payment status, each store's part with its items and status. */
    @GetMapping("/{orderId}")
    public ApiResponse<CustomerOrderView> get(@PathVariable UUID orderId) {
        return ApiResponse.ok(orders.mine(orderId), "Order loaded.");
    }

    /** Cancel the whole order. Only possible while nothing has been dispatched (guide 7.4). */
    @PostMapping("/{orderId}/cancel")
    public ApiResponse<CustomerOrderView> cancel(@PathVariable UUID orderId, @Valid @RequestBody ReasonRequest body) {
        return ApiResponse.ok(orders.cancel(orderId, body.text()), "Order cancelled.");
    }

    /** Cancel one store's part before it is dispatched; the total drops by that part's value after its discount share. */
    @PostMapping("/{orderId}/vendor-orders/{vendorOrderId}/cancel")
    public ApiResponse<CustomerOrderView> cancelPart(@PathVariable UUID orderId, @PathVariable UUID vendorOrderId,
                                                     @Valid @RequestBody ReasonRequest body) {
        return ApiResponse.ok(orders.cancelPart(orderId, vendorOrderId, body.text()), "Items from this store cancelled.");
    }
}
