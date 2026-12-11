package com.multivendor.marketplace.catalog.web;

import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import com.multivendor.marketplace.catalog.query.CatalogRows.ProductCardRow;
import com.multivendor.marketplace.catalog.query.ProductCursor;
import com.multivendor.marketplace.catalog.query.SearchText;
import com.multivendor.marketplace.catalog.query.ProductQueryMapper.BrowseFilter;
import com.multivendor.marketplace.catalog.query.ProductQueryService;
import com.multivendor.marketplace.catalog.web.dto.CatalogDtos.PublicProductResponse;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.api.CursorPage;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;

/** The shop window: search and filters (guide 4.4) over active products of active vendors. */
@Validated
@RestController
@RequestMapping("/api/v1/products")
@RequiredArgsConstructor
public class ProductController {

    private final ProductQueryService queries;
    private final com.multivendor.marketplace.catalog.query.SearchSuggestions suggestions;

    /** Search the shop window: active products of active vendors. Filters: text, category (including sub-categories), vendor, brand, price range, in stock. Sort newest, price_asc or price_desc. Cursor-paginated. Public. */
    @GetMapping
    @SecurityRequirements
    public ResponseEntity<ApiResponse<CursorPage<ProductCardRow>>> browse(
            @RequestParam(required = false) @Size(max = 100) String q,
            @RequestParam(required = false) UUID categoryId,
            @RequestParam(required = false) UUID vendorId,
            @RequestParam(required = false) UUID brandId,
            @RequestParam(required = false) @DecimalMin("0") @DecimalMax("10000000") BigDecimal minPrice,
            @RequestParam(required = false) @DecimalMin("0") @DecimalMax("10000000") BigDecimal maxPrice,
            @RequestParam(defaultValue = "false") boolean inStock,
            @RequestParam(required = false) @Pattern(regexp = "relevance|newest|price_asc|price_desc") String sort,
            @RequestParam(required = false) @Size(max = 200) String cursor,
            @RequestParam(defaultValue = "24") @Min(1) @Max(60) int size) {
        String text = SearchText.text(q);
        var filter = new BrowseFilter(text, SearchText.prefixQuery(q), categoryId, vendorId, minPrice, maxPrice, inStock, brandId);
        // With a search text the best matches come first unless another order is asked for; relevance needs a text.
        String order = sort == null || (ProductCursor.RELEVANCE.equals(sort) && text == null)
                ? (text == null ? ProductCursor.NEWEST : ProductCursor.RELEVANCE) : sort;
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(Duration.ofSeconds(30)).cachePublic())
                .body(ApiResponse.ok(queries.browse(filter, order, cursor, size), "Products loaded."));
    }

    /**
     * As the customer types: up to six products, three categories and three brands whose names match, typos
     * forgiven. Needs at least two letters. Public.
     */
    @GetMapping("/suggestions")
    @SecurityRequirements
    public ResponseEntity<ApiResponse<com.multivendor.marketplace.catalog.query.SearchSuggestions.Suggestions>> suggestions(
            @RequestParam @Size(max = 100) String q) {
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(Duration.ofSeconds(60)).cachePublic())
                .body(ApiResponse.ok(suggestions.suggest(q), "Suggestions loaded."));
    }

    /** A product page by slug: description, images, specifications and active variants with prices and stock flags. Public. */
    @GetMapping("/{slug}")
    @SecurityRequirements
    public ResponseEntity<ApiResponse<PublicProductResponse>> get(@PathVariable @Pattern(regexp = "^[a-z0-9-]{1,180}$") String slug) {
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(Duration.ofSeconds(30)).cachePublic())
                .body(ApiResponse.ok(PublicProductResponse.from(queries.publicProduct(slug)), "Product loaded."));
    }
}
