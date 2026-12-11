package com.multivendor.marketplace.catalog.web;

import com.multivendor.marketplace.shared.kernel.tenant.Feature;
import com.multivendor.marketplace.shared.kernel.tenant.RequiresFeature;
import com.multivendor.marketplace.catalog.product.ProductService;
import com.multivendor.marketplace.catalog.review.ReviewService;
import com.multivendor.marketplace.catalog.review.ReviewService.ReviewView;
import com.multivendor.marketplace.catalog.web.dto.CatalogDtos;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.api.CursorPage;
import com.multivendor.marketplace.shared.kernel.vendor.VendorAccess;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Reviews of a store's products, and its public replies. Needs MANAGE_PRODUCTS. */
@RestController
@RequestMapping("/api/v1/catalog/vendors/{vendorId}/reviews")
@RequiredArgsConstructor
@Validated
@RequiresFeature(Feature.REVIEWS)
public class VendorReviewController {

    private final ReviewService reviews;
    private final VendorAccess access;

    /** Newest first, hidden ones included (with the reason). */
    @GetMapping
    public ApiResponse<CursorPage<ReviewView>> list(@PathVariable UUID vendorId,
                                                    @RequestParam(required = false) @Min(1) @Max(5) Integer rating,
                                                    @RequestParam(required = false) @Size(max = 200) String cursor,
                                                    @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        access.require(vendorId, ProductService.VIEW_REVIEWS);
        return ApiResponse.ok(reviews.forVendor(vendorId, rating, cursor, size), "Reviews loaded.");
    }

    /** Answer a review publicly (replaces an earlier answer). */
    @PutMapping("/{reviewId}/reply")
    public ApiResponse<ReviewView> reply(@PathVariable UUID vendorId, @PathVariable UUID reviewId, @Valid @RequestBody ReplyRequest body) {
        access.require(vendorId, ProductService.REPLY_REVIEWS);
        return ApiResponse.ok(reviews.reply(vendorId, reviewId, body.text().strip()), "Reply posted.");
    }

    @DeleteMapping("/{reviewId}/reply")
    public ApiResponse<ReviewView> removeReply(@PathVariable UUID vendorId, @PathVariable UUID reviewId) {
        access.require(vendorId, ProductService.REPLY_REVIEWS);
        return ApiResponse.ok(reviews.reply(vendorId, reviewId, null), "Reply removed.");
    }

    public record ReplyRequest(@NotBlank @Size(min = 2, max = 1000) @Pattern(regexp = CatalogDtos.SAFE_MULTILINE) String text) {
    }
}
