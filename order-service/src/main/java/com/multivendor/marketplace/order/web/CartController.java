package com.multivendor.marketplace.order.web;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.order.cart.CartService;
import com.multivendor.marketplace.order.checkout.CheckoutService;
import com.multivendor.marketplace.order.checkout.Pricing;
import com.multivendor.marketplace.order.web.dto.OrderDtos.AddToCartRequest;
import com.multivendor.marketplace.order.web.dto.OrderDtos.GuestCartRequest;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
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

/** The customer's cart and checkout summary; a signed-out shopper's cart lives in the browser and is priced here. */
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

    /**
     * Prices a cart kept in the browser by a signed-out shopper: the same answer as the account cart (stores, today's
     * prices and stock, issues), without coupon. Public.
     */
    @PostMapping("/api/v1/cart/guest-quote")
    @SecurityRequirements
    public ApiResponse<QuoteResponse> guestQuote(@Valid @RequestBody GuestCartRequest body) {
        var lines = cart.guestLines(guestItems(body));
        return ApiResponse.ok(lines.isEmpty() ? QuoteResponse.empty() : QuoteResponse.from(pricing.quote(null, lines, null)), "Cart loaded.");
    }

    /**
     * After signing in: moves the browser cart into your cart. An item already there keeps the larger quantity;
     * items no longer on sale, or beyond 50 different items, are left out and counted in the message.
     */
    @PostMapping("/api/v1/cart/merge")
    public ApiResponse<QuoteResponse> merge(@Valid @RequestBody GuestCartRequest body) {
        int left = cart.merge(guestItems(body));
        return ApiResponse.ok(quote(), left == 0 ? "Your cart is saved to your account."
                : left + (left == 1 ? " item" : " items") + " could not be added: no longer on sale, or your cart is full.");
    }

    private static java.util.List<CartService.GuestItem> guestItems(GuestCartRequest body) {
        return body.items().stream().map(i -> new CartService.GuestItem(i.variantId(), i.quantity(), i.priceAtAdd())).toList();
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
        return ApiResponse.ok(QuoteResponse.from(checkout.preview(body.couponCode(), body.addressId())), "Checkout summary calculated.");
    }

    private QuoteResponse quote() {
        var customerId = CurrentUser.require().id();
        var lines = cart.lines(customerId);
        return lines.isEmpty() ? QuoteResponse.empty() : QuoteResponse.from(pricing.quote(customerId, lines, null));
    }
}
