package com.multivendor.marketplace.catalog.product;

import com.multivendor.marketplace.catalog.CatalogErrorCode;
import com.multivendor.marketplace.shared.persistence.BaseEntity;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** A listing owned by exactly one vendor (guide 4.1). Variants are separate rows: see {@link ProductVariant}. */
@Entity
// Deleted drafts are kept with deleted_at set (ProductService.deleteDraft); JPA reads skip them.
@org.hibernate.annotations.SQLRestriction("deleted_at is null")
@Table(name = "products")
public class Product extends BaseEntity {

    @Column(name = "vendor_id", nullable = false, updatable = false)
    private UUID vendorId;

    @Column(name = "category_id", nullable = false)
    private UUID categoryId;

    @Column(name = "brand_id")
    private UUID brandId;

    @Column(nullable = false, length = 150)
    private String title;

    @Column(nullable = false, length = 180, unique = true, updatable = false)
    private String slug;

    @Column(nullable = false, length = 5000)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ProductStatus status = ProductStatus.DRAFT;

    @Column(name = "min_price", precision = 12, scale = 2)
    private BigDecimal minPrice;

    @Column(name = "max_price", precision = 12, scale = 2)
    private BigDecimal maxPrice;

    /** False for a simple product, which carries its own SKU and price; set at creation and never changed. */
    @Column(name = "has_variants", nullable = false, updatable = false)
    private boolean hasVariants = true;

    @Column(length = 64, updatable = false)
    private String sku;

    @Column(precision = 12, scale = 2)
    private BigDecimal price;

    @Column(name = "rejection_reason", length = 500)
    private String rejectionReason;

    @Column(name = "submitted_at")
    private Instant submittedAt;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "reviewed_by")
    private UUID reviewedBy;

    @Column(name = "published_at")
    private Instant publishedAt;

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "product_images", joinColumns = @JoinColumn(name = "product_id"))
    @OrderColumn(name = "position")
    @Column(name = "url", nullable = false, length = 500)
    private List<String> images = new ArrayList<>();

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "product_specifications", joinColumns = @JoinColumn(name = "product_id"))
    @OrderColumn(name = "position")
    private List<Specification> specifications = new ArrayList<>();

    protected Product() {
    }

    public Product(UUID vendorId, UUID categoryId, String title, String slug, String description,
                   List<String> images, List<Specification> specifications) {
        this.vendorId = vendorId;
        this.slug = slug;
        setContent(categoryId, title, description, images, specifications);
    }

    /**
     * Replaces the descriptive content. Approved content goes back to review, so a vendor cannot turn an
     * approved listing into something else (guide 4.5).
     *
     * @return the previous status when the edit sent the product back to review, otherwise {@code null}
     */
    public ProductStatus editContent(UUID categoryId, String title, String description, List<String> images,
                                     List<Specification> specifications, Instant now) {
        requireEditable();
        setContent(categoryId, title, description, images, specifications);
        return backToReviewIfApproved(now);
    }

    /** A structural change made elsewhere (e.g. a new variant): approved products go back to review. */
    public ProductStatus structureChanged(Instant now) {
        requireEditable();
        return backToReviewIfApproved(now);
    }

    public ProductStatus submit(Instant now) {
        ProductStatus previous = transition(ProductStatus.PENDING_APPROVAL);
        submittedAt = now;
        rejectionReason = null;
        return previous;
    }

    public ProductStatus approve(UUID moderator, Instant now) {
        ProductStatus previous = transition(ProductStatus.ACTIVE);
        reviewedAt = now;
        reviewedBy = moderator;
        if (publishedAt == null) {
            publishedAt = now;
        }
        return previous;
    }

    public ProductStatus reject(String reason, UUID moderator, Instant now) {
        ProductStatus previous = transition(ProductStatus.REJECTED);
        rejectionReason = reason;
        reviewedAt = now;
        reviewedBy = moderator;
        return previous;
    }

    public ProductStatus remove(String reason, UUID moderator, Instant now) {
        ProductStatus previous = transition(ProductStatus.REMOVED);
        rejectionReason = reason;
        reviewedAt = now;
        reviewedBy = moderator;
        return previous;
    }

    public ProductStatus hide() {
        if (status != ProductStatus.ACTIVE) {
            throw new BusinessException(CatalogErrorCode.INVALID_PRODUCT_TRANSITION);
        }
        return transition(ProductStatus.HIDDEN);
    }

    public ProductStatus unhide() {
        if (status != ProductStatus.HIDDEN) {
            throw new BusinessException(CatalogErrorCode.INVALID_PRODUCT_TRANSITION);
        }
        return transition(ProductStatus.ACTIVE);
    }

    /** Keeps the listing's price range in step with its active variants. */
    /** Makes a new product a simple item; only before it is first saved. */
    public void makeSimple(String sku, BigDecimal price) {
        this.hasVariants = false;
        this.sku = sku;
        setPrice(price);
    }

    /** A simple product's price; takes effect at once, without review, as for a variant. */
    public void setPrice(BigDecimal price) {
        this.price = price;
        updatePriceRange(price, price);
    }

    public boolean hasVariants() {
        return hasVariants;
    }

    public String getSku() {
        return sku;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public void updatePriceRange(BigDecimal min, BigDecimal max) {
        this.minPrice = min;
        this.maxPrice = max;
    }

    private void setContent(UUID categoryId, String title, String description, List<String> images,
                            List<Specification> specifications) {
        this.categoryId = categoryId;
        this.title = title;
        this.description = description;
        this.images.clear();
        this.images.addAll(images);
        this.specifications.clear();
        this.specifications.addAll(specifications);
    }

    private ProductStatus backToReviewIfApproved(Instant now) {
        if (!status.isApproved()) {
            return null;
        }
        ProductStatus previous = transition(ProductStatus.PENDING_APPROVAL);
        submittedAt = now;
        return previous;
    }

    private void requireEditable() {
        if (status == ProductStatus.REMOVED) {
            throw new BusinessException(CatalogErrorCode.PRODUCT_NOT_EDITABLE);
        }
    }

    private ProductStatus transition(ProductStatus target) {
        if (!status.canTransitionTo(target)) {
            throw new BusinessException(CatalogErrorCode.INVALID_PRODUCT_TRANSITION);
        }
        ProductStatus previous = status;
        status = target;
        return previous;
    }

    public UUID getVendorId() {
        return vendorId;
    }

    public UUID getCategoryId() {
        return categoryId;
    }

    public UUID getBrandId() {
        return brandId;
    }

    /** Set with the content; a brand change on an approved product goes back to review with it. */
    public void assignBrand(UUID brandId) {
        this.brandId = brandId;
    }

    public String getTitle() {
        return title;
    }

    public String getSlug() {
        return slug;
    }

    public String getDescription() {
        return description;
    }

    public ProductStatus getStatus() {
        return status;
    }

    public BigDecimal getMinPrice() {
        return minPrice;
    }

    public BigDecimal getMaxPrice() {
        return maxPrice;
    }

    public String getRejectionReason() {
        return rejectionReason;
    }

    public Instant getSubmittedAt() {
        return submittedAt;
    }

    public Instant getReviewedAt() {
        return reviewedAt;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }

    public List<String> getImages() {
        return List.copyOf(images);
    }

    public List<Specification> getSpecifications() {
        return List.copyOf(specifications);
    }
}
