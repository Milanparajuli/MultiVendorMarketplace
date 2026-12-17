package com.multivendor.marketplace.order.coupon;

import com.multivendor.marketplace.shared.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;

/** A marketplace-funded coupon (guide 2.2, 6.3, 6.5). */
@Entity
@Table(name = "coupons")
public class Coupon extends BaseEntity {

    @Column(name = "code", nullable = false, updatable = false, length = 30)
    private String code;

    @Column(name = "description", length = 200)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "discount_type", nullable = false, length = 10)
    private DiscountType discountType;

    @Column(name = "discount_value", nullable = false, precision = 12, scale = 2)
    private BigDecimal discountValue;

    @Column(name = "max_discount", precision = 12, scale = 2)
    private BigDecimal maxDiscount;

    @Column(name = "min_order_value", nullable = false, precision = 12, scale = 2)
    private BigDecimal minOrderValue;

    @Column(name = "starts_at", nullable = false)
    private Instant startsAt;

    @Column(name = "ends_at", nullable = false)
    private Instant endsAt;

    @Column(name = "usage_limit")
    private Integer usageLimit;

    @Column(name = "per_customer_limit", nullable = false)
    private int perCustomerLimit;

    @Column(name = "used_count", nullable = false)
    private int usedCount;

    @Column(name = "funded_by", nullable = false, length = 20)
    private String fundedBy = "MARKETPLACE";

    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Column(name = "first_order_only", nullable = false)
    private boolean firstOrderOnly;

    @Column(name = "automatic", nullable = false)
    private boolean automatic;

    @Column(name = "every_item", nullable = false)
    private boolean everyItem;

    @Column(name = "category_paths", length = 4000)
    private String categoryPaths;

    protected Coupon() {
    }

    public Coupon(String code, Terms terms) {
        this.code = code;
        update(terms);
    }

    public void update(Terms t) {
        this.description = t.description();
        this.discountType = t.discountType();
        this.discountValue = t.discountValue();
        this.maxDiscount = t.maxDiscount();
        this.minOrderValue = t.minOrderValue() == null ? BigDecimal.ZERO : t.minOrderValue();
        this.startsAt = t.startsAt();
        this.endsAt = t.endsAt();
        this.usageLimit = t.usageLimit();
        this.perCustomerLimit = t.perCustomerLimit();
        this.active = t.active();
        this.firstOrderOnly = t.firstOrderOnly();
        this.automatic = t.automatic() || t.everyItem();
        this.everyItem = t.everyItem();
        this.categoryPaths = !t.everyItem() || t.categoryPaths().isEmpty() ? null : String.join(",", t.categoryPaths());
    }

    /** A festival discount: taken off each unit of the products it covers, without a code. */
    public boolean isEveryItem() {
        return everyItem;
    }

    /** The categories a festival discount is limited to; empty for every product. */
    public List<String> getCategoryPaths() {
        return categoryPaths == null ? List.of() : List.of(categoryPaths.split(","));
    }

    /** Whether a product in this category ("electronics/phones") gets the festival discount. */
    public boolean covers(String categoryPath) {
        return categoryPaths == null || (categoryPath != null
                && getCategoryPaths().stream().anyMatch(p -> categoryPath.equals(p) || categoryPath.startsWith(p + "/")));
    }

    /** A festival discount on one unit: whole rupees, always leaving at least Rs 1 to pay. */
    public BigDecimal unitDiscount(BigDecimal price) {
        BigDecimal off = discountType == DiscountType.FIXED ? discountValue
                : price.multiply(discountValue).divide(BigDecimal.valueOf(10_000), 0, RoundingMode.DOWN);
        return off.min(price.setScale(0, RoundingMode.DOWN).subtract(BigDecimal.ONE)).max(BigDecimal.ZERO).setScale(2, RoundingMode.UNNECESSARY);
    }

    /** Only for a customer's first order (earlier cancelled orders do not count). */
    public boolean isFirstOrderOnly() {
        return firstOrderOnly;
    }

    /** Applied at checkout without a code when the customer qualifies. */
    public boolean isAutomatic() {
        return automatic;
    }

    public boolean isUsableAt(Instant now) {
        return active && !now.isBefore(startsAt) && now.isBefore(endsAt);
    }

    public boolean isExhausted() {
        return usageLimit != null && usedCount >= usageLimit;
    }

    /** The discount on a goods subtotal: whole rupees, never more than the subtotal. */
    public BigDecimal discountFor(BigDecimal subtotal) {
        BigDecimal discount = switch (discountType) {
            case FIXED -> discountValue;
            case PERCENT -> subtotal.multiply(discountValue).divide(BigDecimal.valueOf(10_000), 0, RoundingMode.DOWN);
        };
        if (maxDiscount != null) {
            discount = discount.min(maxDiscount);
        }
        return discount.min(subtotal.setScale(0, RoundingMode.DOWN)).setScale(2, RoundingMode.UNNECESSARY);
    }

    void redeemed() {
        usedCount++;
    }

    void unredeemed() {
        usedCount = Math.max(0, usedCount - 1);
    }

    public String getCode() {
        return code;
    }

    public String getDescription() {
        return description;
    }

    public DiscountType getDiscountType() {
        return discountType;
    }

    public BigDecimal getDiscountValue() {
        return discountValue;
    }

    public BigDecimal getMaxDiscount() {
        return maxDiscount;
    }

    public BigDecimal getMinOrderValue() {
        return minOrderValue;
    }

    public Instant getStartsAt() {
        return startsAt;
    }

    public Instant getEndsAt() {
        return endsAt;
    }

    public Integer getUsageLimit() {
        return usageLimit;
    }

    public int getPerCustomerLimit() {
        return perCustomerLimit;
    }

    public int getUsedCount() {
        return usedCount;
    }

    public String getFundedBy() {
        return fundedBy;
    }

    public boolean isActive() {
        return active;
    }

    public record Terms(String description, DiscountType discountType, BigDecimal discountValue, BigDecimal maxDiscount,
                        BigDecimal minOrderValue, Instant startsAt, Instant endsAt, Integer usageLimit, int perCustomerLimit,
                        boolean active, boolean firstOrderOnly, boolean automatic, boolean everyItem, List<String> categoryPaths) {
    }
}
