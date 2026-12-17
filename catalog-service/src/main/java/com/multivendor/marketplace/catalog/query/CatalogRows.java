package com.multivendor.marketplace.catalog.query;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Flat rows returned by {@link ProductQueryMapper}. */
public final class CatalogRows {

    private CatalogRows() {
    }

    /** A product card in the public shop window. */
    public record ProductCardRow(UUID id, String slug, String title, BigDecimal minPrice, BigDecimal maxPrice, String imageUrl,
                                 boolean inStock, UUID vendorId, String vendorSlug, String vendorName, UUID categoryId,
                                 Instant publishedAt, int ratingCount, BigDecimal ratingAverage) {
    }

    /** A product in back-office lists (vendor's own listings, moderation queue). */
    public record ProductSummaryRow(UUID id, UUID vendorId, String slug, String title, String status, BigDecimal minPrice,
                                    BigDecimal maxPrice, int variantCount, String imageUrl, Instant submittedAt,
                                    Instant updatedAt, boolean hasVariants) {
    }

    /** Public product page header. */
    public record PublicProductRow(UUID id, String slug, String title, String description, BigDecimal minPrice,
                                   BigDecimal maxPrice, UUID vendorId, String vendorSlug, String vendorName, UUID categoryId,
                                   String categoryName, String categoryPath, Instant publishedAt, int ratingCount,
                                   BigDecimal ratingAverage, boolean hasVariants, String sku, boolean inStock, UUID brandId,
                                   String brandSlug, String brandName) {
    }

    public record PublicVariantRow(UUID id, String sku, String name, BigDecimal price, boolean inStock) {
    }

    public record SpecificationRow(String name, String value) {
    }

    /**
     * What an order needs to know about a variant at checkout. {@code sellable} is true only when the product is
     * active, the variant is active and the vendor is active; stock is checked separately by inventory-service.
     */
    public record VariantSnapshotRow(UUID variantId, UUID productId, UUID vendorId, String vendorName, String sku, String productTitle,
                                     String variantName, BigDecimal price, String imageUrl, UUID categoryId,
                                     int commissionRateBps, int returnWindowDays, boolean sellable, String categoryPath) {
    }
}
