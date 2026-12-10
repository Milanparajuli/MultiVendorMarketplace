package com.multivendor.marketplace.catalog.web;

import org.springframework.web.bind.annotation.ResponseStatus;
import com.multivendor.marketplace.catalog.product.ProductService;
import com.multivendor.marketplace.catalog.product.ProductStatus;
import com.multivendor.marketplace.catalog.query.ProductQueryMapper.BackOfficeFilter;
import com.multivendor.marketplace.catalog.query.ProductQueryService;
import com.multivendor.marketplace.catalog.web.dto.CatalogDtos.CreateProductRequest;
import com.multivendor.marketplace.catalog.web.dto.CatalogDtos.ProductResponse;
import com.multivendor.marketplace.catalog.web.dto.CatalogDtos.ProductStatusResponse;
import com.multivendor.marketplace.catalog.web.dto.CatalogDtos.ProductSummaryResponse;
import com.multivendor.marketplace.catalog.web.dto.CatalogDtos.UpdateProductRequest;
import com.multivendor.marketplace.catalog.web.dto.CatalogDtos.VariantRequest;
import com.multivendor.marketplace.catalog.web.dto.CatalogDtos.VariantResponse;
import com.multivendor.marketplace.catalog.web.dto.CatalogDtos.VariantUpdateRequest;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.api.PageResponse;
import com.multivendor.marketplace.shared.persistence.Pages;
import com.multivendor.marketplace.shared.persistence.QueryPage;
import com.multivendor.marketplace.shared.persistence.SqlLike;
import com.multivendor.marketplace.shared.kernel.vendor.VendorAccess;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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

import java.util.Set;
import java.util.UUID;

/** A vendor team's own listings. Every call checks MANAGE_PRODUCTS with vendor-service. */
@Validated
@RestController
@RequestMapping("/api/v1/catalog/vendors/{vendorId}/products")
@RequiredArgsConstructor
public class VendorProductController {

    private static final Set<String> SORTABLE = Set.of("updatedAt", "title", "submittedAt");

    private final ProductService products;
    private final ProductQueryService queries;
    private final VendorAccess access;

    /** The vendor's own products in any status. Paged; filter by status or title. Needs MANAGE_PRODUCTS for the vendor. */
    @GetMapping
    public ApiResponse<PageResponse<ProductSummaryResponse>> list(@PathVariable UUID vendorId,
                                                                  @RequestParam(required = false) ProductStatus status,
                                                                  @RequestParam(required = false) @Size(max = 100) String q,
                                                                  @RequestParam(defaultValue = "0") int page,
                                                                  @RequestParam(defaultValue = "20") int size,
                                                                  @RequestParam(required = false) String sort) {
        access.require(vendorId, ProductService.PERMISSION);
        var pageable = Pages.request(page, size, sort, SORTABLE, Sort.by(Sort.Direction.DESC, "updatedAt"));
        var filter = new BackOfficeFilter(vendorId, status == null ? null : status.name(), SqlLike.contains(q));
        return ApiResponse.ok(queries.search(filter, QueryPage.of(pageable), ProductSummaryResponse::from), "Products loaded.");
    }

    /** Create a product as a draft, with 1-50 variants or as a simple item (send `simple` with SKU and price instead of variants) (SKUs unique within the vendor, compared ignoring case). The vendor must be active. Needs MANAGE_PRODUCTS. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseEntity<ApiResponse<ProductResponse>> create(@PathVariable UUID vendorId, @Valid @RequestBody CreateProductRequest body) {
        var product = products.create(vendorId, body.content().toContent(), body.variantsOrEmpty().stream().map(VariantRequest::toCommand).toList(),
                body.simple() == null ? null : body.simple().toCommand());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(ProductResponse.from(products.get(vendorId, product.getId())), "Product saved as a draft."));
    }

    /** One of the vendor's products, with variants and status history. Needs MANAGE_PRODUCTS. */
    @GetMapping("/{productId}")
    public ApiResponse<ProductResponse> get(@PathVariable UUID vendorId, @PathVariable UUID productId) {
        return ApiResponse.ok(ProductResponse.from(products.get(vendorId, productId)), "Product loaded.");
    }

    /** Replace title, description, category, images and specifications. Send the version you edited; a newer version returns CONCURRENT_MODIFICATION. Editing an approved product hides it until a moderator approves again. Needs MANAGE_PRODUCTS. */
    @PutMapping("/{productId}")
    public ApiResponse<ProductResponse> update(@PathVariable UUID vendorId, @PathVariable UUID productId,
                                               @Valid @RequestBody UpdateProductRequest body) {
        var product = products.updateContent(vendorId, productId, body.content().toContent(), body.version());
        String message = product.getStatus() == ProductStatus.PENDING_APPROVAL && product.getPublishedAt() != null
                ? "Product updated. It is hidden until a moderator approves the changes."
                : "Product updated.";
        return ApiResponse.ok(ProductResponse.from(products.get(vendorId, productId)), message);
    }

    /** Delete a draft that was never submitted. Needs MANAGE_PRODUCTS. */
    @DeleteMapping("/{productId}")
    public ApiResponse<Void> deleteDraft(@PathVariable UUID vendorId, @PathVariable UUID productId) {
        products.deleteDraft(vendorId, productId);
        return ApiResponse.ok("Draft deleted.");
    }

    /** Send for moderation. Needs the minimum number of images, an active variant, an open category and no prohibited words. Needs MANAGE_PRODUCTS and an active vendor. */
    @PostMapping("/{productId}/submit")
    public ApiResponse<ProductStatusResponse> submit(@PathVariable UUID vendorId, @PathVariable UUID productId) {
        return ApiResponse.ok(ProductStatusResponse.from(products.submit(vendorId, productId)), "Product submitted for review.");
    }

    /** Take an active product off sale. Needs MANAGE_PRODUCTS. */
    @PostMapping("/{productId}/hide")
    public ApiResponse<ProductStatusResponse> hide(@PathVariable UUID vendorId, @PathVariable UUID productId) {
        return ApiResponse.ok(ProductStatusResponse.from(products.hide(vendorId, productId, true)), "Product hidden.");
    }

    /** Put a hidden product back on sale without review. Needs MANAGE_PRODUCTS. */
    @PostMapping("/{productId}/show")
    public ApiResponse<ProductStatusResponse> show(@PathVariable UUID vendorId, @PathVariable UUID productId) {
        return ApiResponse.ok(ProductStatusResponse.from(products.hide(vendorId, productId, false)), "Product is visible again.");
    }

    /** Change a simple product's price (one sold without variants). Takes effect at once without review; placed orders keep their price. Needs MANAGE_PRODUCTS. */
    @PutMapping("/{productId}/price")
    public ApiResponse<ProductResponse> setPrice(@PathVariable UUID vendorId, @PathVariable UUID productId,
                                                 @Valid @RequestBody com.multivendor.marketplace.catalog.web.dto.CatalogDtos.PriceRequest body) {
        products.setPrice(vendorId, productId, body.price());
        return ApiResponse.ok(ProductResponse.from(products.get(vendorId, productId)), "Price updated.");
    }

    /** Add a variant. An approved product goes back to review. Needs MANAGE_PRODUCTS. */
    @PostMapping("/{productId}/variants")
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseEntity<ApiResponse<VariantResponse>> addVariant(@PathVariable UUID vendorId, @PathVariable UUID productId,
                                                                   @Valid @RequestBody VariantRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(VariantResponse.from(products.addVariant(vendorId, productId, body.toCommand())), "Variant added."));
    }

    /** Change a variant's name, price or availability; takes effect immediately and does not need review. Placed orders keep their price. Needs MANAGE_PRODUCTS. */
    @PutMapping("/{productId}/variants/{variantId}")
    public ApiResponse<VariantResponse> updateVariant(@PathVariable UUID vendorId, @PathVariable UUID productId,
                                                      @PathVariable UUID variantId, @Valid @RequestBody VariantUpdateRequest body) {
        return ApiResponse.ok(VariantResponse.from(products.updateVariant(vendorId, productId, variantId, body.toCommand())),
                "Variant updated.");
    }

}
