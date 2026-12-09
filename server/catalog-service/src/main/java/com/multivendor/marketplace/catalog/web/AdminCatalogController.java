package com.multivendor.marketplace.catalog.web;

import org.springframework.web.bind.annotation.ResponseStatus;
import com.multivendor.marketplace.catalog.category.CategoryService;
import com.multivendor.marketplace.catalog.moderation.ContentScreen;
import com.multivendor.marketplace.catalog.product.ModerationService;
import com.multivendor.marketplace.catalog.product.ProductStatus;
import com.multivendor.marketplace.catalog.query.ProductQueryMapper.BackOfficeFilter;
import com.multivendor.marketplace.catalog.query.ProductQueryService;
import com.multivendor.marketplace.catalog.web.dto.CatalogDtos.CategoryRequest;
import com.multivendor.marketplace.catalog.web.dto.CatalogDtos.CategoryResponse;
import com.multivendor.marketplace.catalog.web.dto.CatalogDtos.CategoryUpdateRequest;
import com.multivendor.marketplace.catalog.web.dto.CatalogDtos.ProductResponse;
import com.multivendor.marketplace.catalog.web.dto.CatalogDtos.ProductStatusResponse;
import com.multivendor.marketplace.catalog.web.dto.CatalogDtos.ProductSummaryResponse;
import com.multivendor.marketplace.catalog.web.dto.CatalogDtos.ReasonRequest;
import com.multivendor.marketplace.catalog.web.dto.CatalogDtos.TermRequest;
import com.multivendor.marketplace.catalog.web.dto.CatalogDtos.TermResponse;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.api.PageResponse;
import com.multivendor.marketplace.shared.persistence.Pages;
import com.multivendor.marketplace.shared.persistence.QueryPage;
import com.multivendor.marketplace.shared.persistence.SqlLike;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Marketplace staff: moderation (MODERATOR, ADMIN) and catalogue rules — categories with their commission and
 * return terms, and the prohibited list (ADMIN only).
 */
@Validated
@RestController
@RequestMapping("/api/v1/admin/catalog")
@PreAuthorize("hasAnyRole('MODERATOR', 'ADMIN')")
@RequiredArgsConstructor
public class AdminCatalogController {

    private static final Set<String> SORTABLE = Set.of("submittedAt", "updatedAt", "title");

    private final ModerationService moderation;
    private final ProductQueryService queries;
    private final CategoryService categories;
    private final ContentScreen screen;

    /** Moderation queue: products by status (default PENDING_APPROVAL), oldest submission first. MODERATOR or ADMIN. */
    @GetMapping("/products")
    public ApiResponse<PageResponse<ProductSummaryResponse>> products(@RequestParam(defaultValue = "PENDING_APPROVAL") ProductStatus status,
                                                                      @RequestParam(required = false) UUID vendorId,
                                                                      @RequestParam(required = false) @Size(max = 100) String q,
                                                                      @RequestParam(defaultValue = "0") int page,
                                                                      @RequestParam(defaultValue = "20") int size,
                                                                      @RequestParam(required = false) String sort) {
        // Oldest submissions first, so nothing waits in the queue indefinitely.
        var pageable = Pages.request(page, size, sort, SORTABLE, Sort.by(Sort.Direction.ASC, "submittedAt"));
        var filter = new BackOfficeFilter(vendorId, status.name(), SqlLike.contains(q));
        return ApiResponse.ok(queries.search(filter, QueryPage.of(pageable), ProductSummaryResponse::from), "Products loaded.");
    }

    /** Everything about one product, including variants and status history. MODERATOR or ADMIN. */
    @GetMapping("/products/{productId}")
    public ApiResponse<ProductResponse> product(@PathVariable UUID productId) {
        return ApiResponse.ok(ProductResponse.from(moderation.get(productId)), "Product loaded.");
    }

    /** Approve a pending product; it becomes visible if its vendor is active. Moderators cannot approve their own vendor's products. MODERATOR or ADMIN. */
    @PostMapping("/products/{productId}/approve")
    public ApiResponse<ProductStatusResponse> approve(@PathVariable UUID productId) {
        return ApiResponse.ok(ProductStatusResponse.from(moderation.approve(productId)), "Product approved and listed.");
    }

    /** Reject a pending product with a reason the vendor sees; the vendor can fix and resubmit. MODERATOR or ADMIN. */
    @PostMapping("/products/{productId}/reject")
    public ApiResponse<ProductStatusResponse> reject(@PathVariable UUID productId, @Valid @RequestBody ReasonRequest body) {
        return ApiResponse.ok(ProductStatusResponse.from(moderation.reject(productId, body.reason().strip())), "Product rejected.");
    }

    /** Take a product down for breaking the rules. Final. MODERATOR or ADMIN. */
    @PostMapping("/products/{productId}/remove")
    public ApiResponse<ProductStatusResponse> remove(@PathVariable UUID productId, @Valid @RequestBody ReasonRequest body) {
        return ApiResponse.ok(ProductStatusResponse.from(moderation.remove(productId, body.reason().strip())), "Product removed.");
    }

    /** All categories, including inactive ones, with commission rate (basis points) and return window. MODERATOR or ADMIN. */
    @GetMapping("/categories")
    public ApiResponse<List<CategoryResponse>> categories() {
        return ApiResponse.ok(categories.list(true).stream().map(CategoryResponse::from).toList(), "Categories loaded.");
    }

    /** Create a category (at most three levels). Its commission and return window apply to future orders. ADMIN only. */
    @PostMapping("/categories")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<CategoryResponse>> createCategory(@Valid @RequestBody CategoryRequest body) {
        var category = categories.create(body.parentId(), body.name(), body.commissionRateBps(), body.returnWindowDays());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(CategoryResponse.from(category), "Category created."));
    }

    /** Rename a category, change its commission rate or return window, or close it to new listings. Past orders keep their rates. ADMIN only. */
    @PutMapping("/categories/{categoryId}")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<CategoryResponse> updateCategory(@PathVariable UUID categoryId, @Valid @RequestBody CategoryUpdateRequest body) {
        var category = categories.update(categoryId, body.name(), body.commissionRateBps(), body.returnWindowDays(), body.active());
        return ApiResponse.ok(CategoryResponse.from(category), "Category updated. New rates apply to future orders only.");
    }

    /** The prohibited list: words that block a listing from being submitted. MODERATOR or ADMIN. */
    @GetMapping("/prohibited-terms")
    public ApiResponse<List<TermResponse>> terms() {
        return ApiResponse.ok(screen.list().stream().map(TermResponse::from).toList(), "Prohibited terms loaded.");
    }

    /** Add a word or phrase to the prohibited list (matched as whole words, ignoring case and accents). ADMIN only. */
    @PostMapping("/prohibited-terms")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<TermResponse>> addTerm(@Valid @RequestBody TermRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(TermResponse.from(screen.add(body.term(), CurrentUser.require().id())), "Prohibited term added."));
    }

    /** Remove a term from the prohibited list. ADMIN only. */
    @DeleteMapping("/prohibited-terms/{termId}")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Void> removeTerm(@PathVariable UUID termId) {
        screen.remove(termId);
        return ApiResponse.ok("Prohibited term removed.");
    }
}
