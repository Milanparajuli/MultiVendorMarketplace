package com.multivendor.marketplace.catalog.web;

import com.multivendor.marketplace.shared.kernel.tenant.Feature;
import com.multivendor.marketplace.shared.kernel.tenant.RequiresFeature;
import com.multivendor.marketplace.catalog.review.ReviewService;
import com.multivendor.marketplace.catalog.review.ReviewService.ReviewView;
import com.multivendor.marketplace.catalog.web.dto.CatalogDtos;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.api.CursorPage;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Review moderation. MODERATOR or ADMIN. */
@RestController
@RequestMapping("/api/v1/admin/catalog/reviews")
@RequiredArgsConstructor
@Validated
@PreAuthorize("hasAnyRole('MODERATOR', 'ADMIN')")
@RequiresFeature(Feature.REVIEWS)
public class AdminReviewController {

    private final ReviewService reviews;

    /** Newest first, optionally by status (VISIBLE, HIDDEN) and star rating. */
    @GetMapping
    public ApiResponse<CursorPage<ReviewView>> list(@RequestParam(required = false) @Pattern(regexp = "VISIBLE|HIDDEN") String status,
                                                    @RequestParam(required = false) @Min(1) @Max(5) Integer rating,
                                                    @RequestParam(required = false) @Size(max = 200) String cursor,
                                                    @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        return ApiResponse.ok(reviews.all(status, rating, cursor, size), "Reviews loaded.");
    }

    /** Take a review down; it no longer shows or counts in the rating. The store still sees it, with the reason. */
    @PostMapping("/{reviewId}/hide")
    public ApiResponse<ReviewView> hide(@PathVariable UUID reviewId, @Valid @RequestBody HideRequest body) {
        return ApiResponse.ok(reviews.moderate(reviewId, body.reason().strip()), "Review hidden.");
    }

    @PostMapping("/{reviewId}/show")
    public ApiResponse<ReviewView> show(@PathVariable UUID reviewId) {
        return ApiResponse.ok(reviews.moderate(reviewId, null), "Review shown again.");
    }

    public record HideRequest(@NotBlank @Size(min = 5, max = 300) @Pattern(regexp = CatalogDtos.SAFE_TEXT) String reason) {
    }
}
