package com.multivendor.marketplace.catalog.web;

import com.multivendor.marketplace.shared.kernel.tenant.Feature;
import com.multivendor.marketplace.shared.kernel.tenant.RequiresFeature;
import com.multivendor.marketplace.catalog.discovery.ProductCards;
import com.multivendor.marketplace.catalog.discovery.ProductViews;
import com.multivendor.marketplace.catalog.discovery.Recommendations;
import com.multivendor.marketplace.catalog.discovery.Recommendations.Recommended;
import com.multivendor.marketplace.catalog.discovery.StockAlerts;
import com.multivendor.marketplace.catalog.query.CatalogRows.ProductCardRow;
import com.multivendor.marketplace.catalog.review.ReviewService;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.security.AuthenticatedUser;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.shared.kernel.security.Role;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Product discovery for shoppers: recommendations (customers also viewed, frequently bought together, recommended
 * for you, trending), recently viewed, back-in-stock alerts and the customer's own reviews. Guests are told apart by
 * the browser's random {@code X-Visitor-Id}; signed-in customers by their account.
 */
@Validated
@RestController
@RequiredArgsConstructor
public class DiscoveryController {

    static final String VISITOR = "^[A-Za-z0-9-]{8,64}$";

    private final Recommendations recommendations;
    private final ProductViews views;
    private final ProductCards cards;
    private final StockAlerts alerts;
    private final ReviewService reviews;

    /** Record that the shopper opened the product page (one per visitor, product and day counts). Public. */
    @PostMapping("/api/v1/products/{productId}/views")
    @SecurityRequirements
    public ApiResponse<Void> view(@PathVariable UUID productId,
                                  @RequestHeader(name = "X-Visitor-Id", required = false) @Pattern(regexp = VISITOR) String visitorId) {
        views.record(productId, customerId(), visitorId);
        return ApiResponse.ok("View recorded.");
    }

    /** "Customers also viewed": viewed or bought by the same people, then similar products. Public. */
    @RequiresFeature(Feature.RECOMMENDATIONS)
    @GetMapping("/api/v1/products/{productId}/similar")
    @SecurityRequirements
    public ApiResponse<List<Recommended>> similar(@PathVariable UUID productId, @RequestParam(defaultValue = "12") @Min(1) @Max(24) int size) {
        return ApiResponse.ok(recommendations.similar(productId, size), "Similar products loaded.");
    }

    /** "Frequently bought together": bought by the same customers; until there are such, popular complements. Public. */
    @RequiresFeature(Feature.RECOMMENDATIONS)
    @GetMapping("/api/v1/products/{productId}/bought-together")
    @SecurityRequirements
    public ApiResponse<List<Recommended>> boughtTogether(@PathVariable UUID productId,
                                                         @RequestParam(defaultValue = "4") @Min(1) @Max(12) int size) {
        return ApiResponse.ok(recommendations.boughtTogether(productId, size), "Products loaded.");
    }

    /** Popular now, in a category (and its sub-categories) or overall. Public. */
    @RequiresFeature(Feature.RECOMMENDATIONS)
    @GetMapping("/api/v1/catalog/recommendations/trending")
    @SecurityRequirements
    public ApiResponse<List<Recommended>> trending(@RequestParam(required = false) UUID categoryId,
                                                   @RequestParam(defaultValue = "12") @Min(1) @Max(48) int size) {
        return ApiResponse.ok(recommendations.trending(categoryId, size), "Trending products loaded.");
    }

    /**
     * Personal recommendations from what the customer viewed, bought and saved; a guest sends the products it saw
     * (newest first, from the browser). With no history at all, what is popular. Public.
     */
    @RequiresFeature(Feature.RECOMMENDATIONS)
    @GetMapping("/api/v1/catalog/recommendations/for-you")
    @SecurityRequirements
    public ApiResponse<List<Recommended>> forYou(@RequestParam(required = false) @Size(max = 30) List<UUID> seen,
                                                 @RequestParam(defaultValue = "12") @Min(1) @Max(48) int size) {
        return ApiResponse.ok(recommendations.forYou(customerId(), seen == null ? List.of() : seen, size), "Recommendations loaded.");
    }

    /** Your recently viewed products, newest first. */
    @GetMapping("/api/v1/catalog/recently-viewed")
    @PreAuthorize("hasRole('CUSTOMER')")
    public ApiResponse<List<ProductCardRow>> recentlyViewed(@RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        return ApiResponse.ok(cards.inOrder(views.recent(CurrentUser.require().id(), size)), "Recently viewed loaded.");
    }

    /** Clear your browsing history (it also stops shaping your recommendations). */
    @DeleteMapping("/api/v1/catalog/recently-viewed")
    @PreAuthorize("hasRole('CUSTOMER')")
    public ApiResponse<Void> clearRecentlyViewed() {
        views.forget(CurrentUser.require().id());
        return ApiResponse.ok("Browsing history cleared.");
    }

    /** Products of guests' local history, as cards (sold-out and removed ones dropped). Public. */
    @GetMapping("/api/v1/catalog/cards")
    @SecurityRequirements
    public ApiResponse<List<ProductCardRow>> cards(@RequestParam @Size(min = 1, max = 50) List<UUID> ids) {
        return ApiResponse.ok(cards.inOrder(ids), "Products loaded.");
    }

    /** The variants of this product you are waiting for. */
    @RequiresFeature(Feature.BACK_IN_STOCK_ALERTS)
    @GetMapping("/api/v1/products/{productId}/stock-alerts")
    @PreAuthorize("hasRole('CUSTOMER')")
    public ApiResponse<List<UUID>> waiting(@PathVariable UUID productId) {
        return ApiResponse.ok(alerts.waiting(CurrentUser.require().id(), productId), "Alerts loaded.");
    }

    /** Tell me when this sold-out variant (a simple product: its own id) is back in stock. */
    @RequiresFeature(Feature.BACK_IN_STOCK_ALERTS)
    @PutMapping("/api/v1/products/{productId}/stock-alerts/{variantId}")
    @PreAuthorize("hasRole('CUSTOMER')")
    public ApiResponse<Void> subscribe(@PathVariable UUID productId, @PathVariable UUID variantId) {
        alerts.subscribe(CurrentUser.require().id(), productId, variantId);
        return ApiResponse.ok("We will let you know when it is back.");
    }

    @RequiresFeature(Feature.BACK_IN_STOCK_ALERTS)

    @DeleteMapping("/api/v1/products/{productId}/stock-alerts/{variantId}")
    @PreAuthorize("hasRole('CUSTOMER')")
    public ApiResponse<Void> unsubscribe(@PathVariable UUID productId, @PathVariable UUID variantId) {
        alerts.unsubscribe(CurrentUser.require().id(), variantId);
        return ApiResponse.ok("Alert removed.");
    }

    /** Your reviews (hidden ones with the reason) and the delivered products still waiting for your review. */
    @RequiresFeature(Feature.REVIEWS)
    @GetMapping("/api/v1/catalog/me/reviews")
    @PreAuthorize("hasRole('CUSTOMER')")
    public ApiResponse<MyReviews> myReviews() {
        UUID me = CurrentUser.require().id();
        return ApiResponse.ok(new MyReviews(reviews.written(me), reviews.toReview(me)), "Your reviews loaded.");
    }

    public record MyReviews(List<ReviewService.ReviewView> written, List<ReviewService.ToReview> toReview) {
    }

    /** The signed-in customer, or null (guests, and staff browsing the shop: their views do not shape anything). */
    static UUID customerId() {
        return CurrentUser.find().filter(u -> u.roles().contains(Role.CUSTOMER)).map(AuthenticatedUser::id).orElse(null);
    }
}
