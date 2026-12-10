package com.multivendor.marketplace.catalog.web;

import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import com.multivendor.marketplace.catalog.query.CatalogRows.ProductCardRow;
import com.multivendor.marketplace.catalog.query.ProductCursor;
import com.multivendor.marketplace.catalog.query.ProductQueryMapper.BrowseFilter;
import com.multivendor.marketplace.catalog.query.ProductQueryService;
import com.multivendor.marketplace.catalog.web.dto.CatalogDtos.PublicProductResponse;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.api.CursorPage;
import com.multivendor.marketplace.shared.persistence.SqlLike;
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
            @RequestParam(defaultValue = ProductCursor.NEWEST) @Pattern(regexp = "newest|price_asc|price_desc") String sort,
            @RequestParam(required = false) @Size(max = 200) String cursor,
            @RequestParam(defaultValue = "24") @Min(1) @Max(60) int size) {
        var filter = new BrowseFilter(SqlLike.contains(q), categoryId, vendorId, minPrice, maxPrice, inStock, brandId);
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(Duration.ofSeconds(30)).cachePublic())
                .body(ApiResponse.ok(queries.browse(filter, sort, cursor, size), "Products loaded."));
    }

    /** A product page by slug: description, images, specifications and active variants with prices and stock flags. Public. */
    @GetMapping("/{slug}")
    @SecurityRequirements
    public ResponseEntity<ApiResponse<PublicProductResponse>> get(@PathVariable @Pattern(regexp = "^[a-z0-9-]{1,180}$") String slug) {
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(Duration.ofSeconds(30)).cachePublic())
                .body(ApiResponse.ok(PublicProductResponse.from(queries.publicProduct(slug)), "Product loaded."));
    }
}
