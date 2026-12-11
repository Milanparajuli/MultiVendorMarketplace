package com.multivendor.marketplace.catalog.web;

import com.multivendor.marketplace.shared.kernel.tenant.Feature;
import com.multivendor.marketplace.shared.kernel.tenant.RequiresFeature;
import com.multivendor.marketplace.catalog.review.ReviewService;
import com.multivendor.marketplace.catalog.review.ReviewService.Mine;
import com.multivendor.marketplace.catalog.review.ReviewService.ReviewView;
import com.multivendor.marketplace.catalog.review.ReviewService.Summary;
import com.multivendor.marketplace.catalog.web.dto.CatalogDtos;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.api.CursorPage;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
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

/** A product's reviews: anyone reads them; a customer who received the product writes one. */
@RestController
@RequestMapping("/api/v1/products/{productId}/reviews")
@RequiredArgsConstructor
@Validated
@RequiresFeature(Feature.REVIEWS)
public class ReviewController {

    private final ReviewService reviews;

    /** The rating summary and the visible reviews, newest first; `rating` shows only one star rating. Public. */
    @GetMapping
    @SecurityRequirements
    public ApiResponse<ProductReviews> list(@PathVariable UUID productId,
                                            @RequestParam(required = false) @Min(1) @Max(5) Integer rating,
                                            @RequestParam(required = false) @Size(max = 200) String cursor,
                                            @RequestParam(defaultValue = "10") @Min(1) @Max(50) int size) {
        CursorPage<ReviewView> page = reviews.forProduct(productId, rating, cursor, size);
        return ApiResponse.ok(new ProductReviews(reviews.summary(productId),
                new CursorPage<>(page.content().stream().map(ReviewView::forPublic).toList(), page.nextCursor(), page.hasMore())), "Reviews loaded.");
    }

    /** Whether you may review the product (it was delivered to you), and your review if you wrote one. */
    @GetMapping("/mine")
    public ApiResponse<Mine> mine(@PathVariable UUID productId) {
        return ApiResponse.ok(reviews.mine(productId), "Review loaded.");
    }

    /** Write or replace your review. Needs the product to have been delivered to you. */
    @PutMapping("/mine")
    public ApiResponse<ReviewView> write(@PathVariable UUID productId, @Valid @RequestBody ReviewRequest body) {
        return ApiResponse.ok(reviews.write(productId, body.rating(), blankToNull(body.title()), blankToNull(body.body())), "Thank you for your review.");
    }

    /** Delete your review. */
    @DeleteMapping("/mine")
    public ApiResponse<Void> delete(@PathVariable UUID productId) {
        reviews.deleteMine(productId);
        return ApiResponse.ok("Review deleted.");
    }

    static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    public record ReviewRequest(@Min(1) @Max(5) int rating,
                                @Size(max = 120) @Pattern(regexp = CatalogDtos.SAFE_TEXT) String title,
                                @Size(max = 2000) @Pattern(regexp = CatalogDtos.SAFE_MULTILINE) String body) {
    }

    public record ProductReviews(Summary summary, CursorPage<ReviewView> reviews) {
    }
}
