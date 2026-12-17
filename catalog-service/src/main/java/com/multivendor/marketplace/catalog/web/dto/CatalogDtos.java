package com.multivendor.marketplace.catalog.web.dto;

import com.multivendor.marketplace.catalog.category.Category;
import com.multivendor.marketplace.catalog.moderation.ProhibitedTerm;
import com.multivendor.marketplace.catalog.product.Product;
import com.multivendor.marketplace.catalog.product.ProductCommands;
import com.multivendor.marketplace.catalog.product.ProductService.ProductDetails;
import com.multivendor.marketplace.catalog.product.ProductStatus;
import com.multivendor.marketplace.catalog.product.ProductStatusChange;
import com.multivendor.marketplace.catalog.product.ProductVariant;
import com.multivendor.marketplace.catalog.product.Specification;
import com.multivendor.marketplace.catalog.query.CatalogRows;
import com.multivendor.marketplace.catalog.query.ProductQueryService.PublicProduct;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class CatalogDtos {

    /** Text that renders as plain text: no angle brackets, no control characters. */
    public static final String SAFE_TEXT = "^[^<>\\p{Cntrl}]*$";
    /** Like {@link #SAFE_TEXT} but allows line breaks, for descriptions. */
    public static final String SAFE_MULTILINE = "^[^<>\\x00-\\x09\\x0B\\x0C\\x0E-\\x1F\\x7F]*$";
    public static final String SKU = "^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$";
    /** A picture uploaded through /api/v1/files. */
    public static final String MEDIA_PATH = "^/api/gw/files/[0-9a-f-]{36}/products/[0-9a-f-]{36}\\.(png|jpg|webp)$";
    public static final String IMAGE_URL = "(" + "^https://[A-Za-z0-9.-]{1,253}(:[0-9]{1,5})?/[^\\s<>\"']{0,480}$" + ")|(" + MEDIA_PATH + ")";
    public static final String HTTPS_URL = "^https://[A-Za-z0-9.-]{1,253}(:[0-9]{1,5})?/[^\\s<>\"']{0,480}$";

    private CatalogDtos() {
    }

    // ---- requests -------------------------------------------------------------------------------------------

    public record CategoryRequest(
            UUID parentId,
            @NotBlank @Size(max = 80) @Pattern(regexp = SAFE_TEXT) String name,
            @Min(0) @Max(5000) int commissionRateBps,
            @Min(0) @Max(90) int returnWindowDays) {
    }

    public record CategoryUpdateRequest(
            @NotBlank @Size(max = 80) @Pattern(regexp = SAFE_TEXT) String name,
            @Min(0) @Max(5000) int commissionRateBps,
            @Min(0) @Max(90) int returnWindowDays,
            boolean active) {
    }

    public record TermRequest(@NotBlank @Size(min = 2, max = 60) @Pattern(regexp = SAFE_TEXT) String term) {
    }

    public record SpecificationDto(
            @NotBlank @Size(max = 60) @Pattern(regexp = SAFE_TEXT) String name,
            @NotBlank @Size(max = 200) @Pattern(regexp = SAFE_TEXT) String value) {

        static SpecificationDto from(Specification s) {
            return new SpecificationDto(s.getName(), s.getValue());
        }
    }

    public record ProductContentRequest(
            @NotNull UUID categoryId,
            @NotBlank @Size(min = 3, max = 150) @Pattern(regexp = SAFE_TEXT) String title,
            @NotBlank @Size(max = 5000) @Pattern(regexp = SAFE_MULTILINE) String description,
            @NotNull @Size(max = 10) List<@NotBlank @Size(max = 500) @Pattern(regexp = IMAGE_URL, message = "must be an uploaded picture or an https URL") String> images,
            @NotNull @Size(max = 30) List<@Valid @NotNull SpecificationDto> specifications,
            UUID brandId) {

        public ProductCommands.Content toContent() {
            return new ProductCommands.Content(categoryId, title.strip(), description.strip(), List.copyOf(images),
                    specifications.stream().map(s -> new Specification(s.name().strip(), s.value().strip())).toList(), brandId);
        }
    }

    /** Either variants (1-50) or simple: one item with its own SKU and price, for a product without variants. */
    public record CreateProductRequest(
            @NotNull @Valid ProductContentRequest content,
            @Size(max = 50) List<@Valid @NotNull VariantRequest> variants,
            @Valid SimpleItemRequest simple) {

        public List<VariantRequest> variantsOrEmpty() {
            return variants == null ? List.of() : variants;
        }
    }

    public record SimpleItemRequest(
            @NotBlank @Pattern(regexp = SKU) String sku,
            @NotNull @DecimalMin("1.00") @DecimalMax("10000000.00") @Digits(integer = 10, fraction = 2) BigDecimal price) {

        public ProductCommands.SimpleItem toCommand() {
            return new ProductCommands.SimpleItem(sku, price);
        }
    }

    public record PriceRequest(
            @NotNull @DecimalMin("1.00") @DecimalMax("10000000.00") @Digits(integer = 10, fraction = 2) BigDecimal price) {
    }

    public record UpdateProductRequest(
            @NotNull @Valid ProductContentRequest content,
            @NotNull @PositiveOrZero Long version) {
    }

    public record VariantRequest(
            @NotBlank @Pattern(regexp = SKU) String sku,
            @NotBlank @Size(max = 80) @Pattern(regexp = SAFE_TEXT) String name,
            @NotNull @DecimalMin("1.00") @DecimalMax("10000000.00") @Digits(integer = 10, fraction = 2) BigDecimal price) {

        public ProductCommands.NewVariant toCommand() {
            return new ProductCommands.NewVariant(sku, name, price);
        }
    }

    public record VariantUpdateRequest(
            @NotBlank @Size(max = 80) @Pattern(regexp = SAFE_TEXT) String name,
            @NotNull @DecimalMin("1.00") @DecimalMax("10000000.00") @Digits(integer = 10, fraction = 2) BigDecimal price,
            boolean active) {

        public ProductCommands.VariantChange toCommand() {
            return new ProductCommands.VariantChange(name, price, active);
        }
    }

    public record ReasonRequest(@NotBlank @Size(min = 5, max = 500) @Pattern(regexp = SAFE_MULTILINE) String reason) {
    }

    // ---- responses ------------------------------------------------------------------------------------------

    public record CategoryResponse(UUID id, UUID parentId, String name, String slug, String path, int depth,
                                   int commissionRateBps, int returnWindowDays, boolean active) {

        public static CategoryResponse from(Category c) {
            return new CategoryResponse(c.getId(), c.getParentId(), c.getName(), c.getSlug(), c.getPath(), c.getDepth(),
                    c.getCommissionRateBps(), c.getReturnWindowDays(), c.isActive());
        }
    }

    /** Public category: the commission rate is an internal business term and is not shown to customers. */
    public record PublicCategoryResponse(UUID id, UUID parentId, String name, String slug, String path, int depth,
                                         int returnWindowDays) {

        public static PublicCategoryResponse from(Category c) {
            return new PublicCategoryResponse(c.getId(), c.getParentId(), c.getName(), c.getSlug(), c.getPath(), c.getDepth(),
                    c.getReturnWindowDays());
        }
    }

    public record TermResponse(UUID id, String term, Instant createdAt) {

        public static TermResponse from(ProhibitedTerm t) {
            return new TermResponse(t.getId(), t.getTerm(), t.getCreatedAt());
        }
    }

    public record VariantResponse(UUID id, String sku, String name, BigDecimal price, boolean active, boolean inStock,
                                  long version) {

        public static VariantResponse from(ProductVariant v) {
            return new VariantResponse(v.getId(), v.getSku(), v.getName(), v.getPrice(), v.isActive(), v.isInStock(), v.getVersion());
        }
    }

    public record StatusChangeResponse(ProductStatus from, ProductStatus to, String reason, Instant at) {

        static StatusChangeResponse from(ProductStatusChange c) {
            return new StatusChangeResponse(c.getFromStatus(), c.getToStatus(), c.getReason(), c.getCreatedAt());
        }
    }

    /** Full product as its vendor and the moderators see it. */
    public record ProductResponse(UUID id, UUID vendorId, UUID categoryId, String title, String slug, String description,
                                  ProductStatus status, String rejectionReason, BigDecimal minPrice, BigDecimal maxPrice,
                                  List<String> images, List<SpecificationDto> specifications, List<VariantResponse> variants,
                                  List<StatusChangeResponse> history, Instant submittedAt, Instant publishedAt, long version,
                                  boolean hasVariants, String sku, BigDecimal price, UUID brandId) {

        public static ProductResponse from(ProductDetails d) {
            Product p = d.product();
            return new ProductResponse(p.getId(), p.getVendorId(), p.getCategoryId(), p.getTitle(), p.getSlug(), p.getDescription(),
                    p.getStatus(), p.getRejectionReason(), p.getMinPrice(), p.getMaxPrice(), d.images(),
                    d.specifications().stream().map(SpecificationDto::from).toList(),
                    d.variants().stream().map(VariantResponse::from).toList(),
                    d.history().stream().map(StatusChangeResponse::from).toList(),
                    p.getSubmittedAt(), p.getPublishedAt(), p.getVersion(), p.hasVariants(), p.getSku(), p.getPrice(),
                    p.getBrandId());
        }
    }

    /** Short confirmation after a status change. */
    public record ProductStatusResponse(UUID id, ProductStatus status, long version) {

        public static ProductStatusResponse from(Product p) {
            return new ProductStatusResponse(p.getId(), p.getStatus(), p.getVersion());
        }
    }

    public record ProductSummaryResponse(UUID id, UUID vendorId, String slug, String title, String status, BigDecimal minPrice,
                                         BigDecimal maxPrice, int variantCount, String imageUrl, Instant submittedAt,
                                         Instant updatedAt, boolean hasVariants) {

        public static ProductSummaryResponse from(CatalogRows.ProductSummaryRow r) {
            return new ProductSummaryResponse(r.id(), r.vendorId(), r.slug(), r.title(), r.status(), r.minPrice(), r.maxPrice(),
                    r.variantCount(), r.imageUrl(), r.submittedAt(), r.updatedAt(), r.hasVariants());
        }
    }

    public record PublicProductResponse(UUID id, String slug, String title, String description, BigDecimal minPrice,
                                        BigDecimal maxPrice, boolean inStock, VendorRef vendor, CategoryRef category,
                                        List<String> images, List<SpecificationDto> specifications,
                                        List<CatalogRows.PublicVariantRow> variants, int ratingCount, BigDecimal ratingAverage,
                                        boolean hasVariants, String sku, BrandRef brand) {

        public static PublicProductResponse from(PublicProduct d) {
            CatalogRows.PublicProductRow p = d.product();
            return new PublicProductResponse(p.id(), p.slug(), p.title(), p.description(), p.minPrice(), p.maxPrice(),
                    p.hasVariants() ? d.variants().stream().anyMatch(CatalogRows.PublicVariantRow::inStock) : p.inStock(),
                    new VendorRef(p.vendorId(), p.vendorSlug(), p.vendorName()),
                    new CategoryRef(p.categoryId(), p.categoryName(), p.categoryPath()), d.images(),
                    d.specifications().stream().map(s -> new SpecificationDto(s.name(), s.value())).toList(), d.variants(),
                    p.ratingCount(), p.ratingAverage(), p.hasVariants(), p.sku(),
                    p.brandId() == null ? null : new BrandRef(p.brandId(), p.brandSlug(), p.brandName()));
        }
    }

    public record VendorRef(UUID id, String slug, String name) {
    }

    public record CategoryRef(UUID id, String name, String path) {
    }

    public record BrandRef(UUID id, String slug, String name) {
    }
}
