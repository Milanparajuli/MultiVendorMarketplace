package com.multivendor.marketplace.order.web;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.order.cart.CartService;
import com.multivendor.marketplace.order.checkout.CheckoutService;
import com.multivendor.marketplace.order.checkout.Pricing;
import com.multivendor.marketplace.order.web.dto.OrderDtos.AddToCartRequest;
import com.multivendor.marketplace.order.web.dto.OrderDtos.PreviewRequest;
import com.multivendor.marketplace.order.web.dto.OrderDtos.QuantityRequest;
import com.multivendor.marketplace.order.web.dto.OrderDtos.QuoteResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** The signed-in customer's cart and checkout summary. */
@RestController
@RequiredArgsConstructor
public class CartController {

    private final CartService cart;
    private final Pricing pricing;
    private final CheckoutService checkout;

    /** Your cart grouped by store, with today's prices and stock; lines needing attention carry an issue. */
    @GetMapping("/api/v1/cart")
    public ApiResponse<QuoteResponse> view() {
        return ApiResponse.ok(quote(), "Cart loaded.");
    }

    /** Add an item (the quantity is added to what is already in the cart, up to 100). Only items on sale can be added; at most 50 different items. */
    @PostMapping("/api/v1/cart/items")
    public ApiResponse<QuoteResponse> add(@Valid @RequestBody AddToCartRequest body) {
        cart.add(body.variantId(), body.quantity());
        return ApiResponse.ok(quote(), "Item added to your cart.");
    }

    /** Change the quantity of an item in your cart. */
    @PutMapping("/api/v1/cart/items/{variantId}")
    public ApiResponse<QuoteResponse> setQuantity(@PathVariable UUID variantId, @Valid @RequestBody QuantityRequest body) {
        cart.setQuantity(variantId, body.quantity());
        return ApiResponse.ok(quote(), "Cart updated.");
    }

    /** Remove an item from your cart. */
    @DeleteMapping("/api/v1/cart/items/{variantId}")
    public ApiResponse<QuoteResponse> remove(@PathVariable UUID variantId) {
        cart.remove(variantId);
        return ApiResponse.ok(quote(), "Item removed from your cart.");
    }

    /** Empty your cart. */
    @DeleteMapping("/api/v1/cart")
    public ApiResponse<Void> clear() {
        cart.clear();
        return ApiResponse.ok("Cart emptied.");
    }

    /**
     * The checkout summary (guide 6.4): goods, coupon (spread over the items in proportion to their value), delivery
     * charge and the total to pay. Send the total back when placing the order. Coupon problems are reported as errors.
     */
    @PostMapping("/api/v1/checkout/preview")
    public ApiResponse<QuoteResponse> preview(@Valid @RequestBody PreviewRequest body) {
        return ApiResponse.ok(QuoteResponse.from(checkout.preview(body.couponCode())), "Checkout summary calculated.");
    }

    private QuoteResponse quote() {
        var customerId = CurrentUser.require().id();
        var lines = cart.lines(customerId);
        return lines.isEmpty() ? QuoteResponse.empty() : QuoteResponse.from(pricing.quote(customerId, lines, null));
    }
}
