package com.multivendor.marketplace.order.orders;

import com.multivendor.marketplace.shared.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/** One line of a vendor order, with the price, discount share and commission rate frozen at checkout (guide 6.7). */
@Entity
@Table(name = "order_items")
public class OrderItem extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "vendor_order_id", nullable = false, updatable = false)
    private VendorOrder vendorOrder;

    @Column(name = "variant_id", nullable = false, updatable = false)
    private UUID variantId;

    @Column(name = "product_id", nullable = false, updatable = false)
    private UUID productId;

    @Column(name = "sku", nullable = false, updatable = false, length = 64)
    private String sku;

    @Column(name = "product_title", nullable = false, updatable = false, length = 150)
    private String productTitle;

    @Column(name = "variant_name", nullable = false, updatable = false, length = 80)
    private String variantName;

    @Column(name = "image_url", updatable = false, length = 500)
    private String imageUrl;

    @Column(name = "unit_price", nullable = false, updatable = false, precision = 12, scale = 2)
    private BigDecimal unitPrice;

    @Column(name = "quantity", nullable = false, updatable = false)
    private int quantity;

    @Column(name = "line_total", nullable = false, updatable = false, precision = 12, scale = 2)
    private BigDecimal lineTotal;

    @Column(name = "discount_share", nullable = false, updatable = false, precision = 12, scale = 2)
    private BigDecimal discountShare;

    @Column(name = "net_amount", nullable = false, updatable = false, precision = 12, scale = 2)
    private BigDecimal netAmount;

    @Column(name = "commission_rate_bps", nullable = false, updatable = false)
    private int commissionRateBps;

    @Column(name = "return_window_days", nullable = false, updatable = false)
    private int returnWindowDays;

    @Column(name = "return_window_ends_at")
    private Instant returnWindowEndsAt;

    protected OrderItem() {
    }

    OrderItem(VendorOrder vendorOrder, Line line) {
        this.vendorOrder = vendorOrder;
        this.variantId = line.variantId();
        this.productId = line.productId();
        this.sku = line.sku();
        this.productTitle = line.productTitle();
        this.variantName = line.variantName();
        this.imageUrl = line.imageUrl();
        this.unitPrice = line.unitPrice();
        this.quantity = line.quantity();
        this.lineTotal = line.unitPrice().multiply(BigDecimal.valueOf(line.quantity()));
        this.discountShare = line.discountShare();
        this.netAmount = lineTotal.subtract(line.discountShare());
        this.commissionRateBps = line.commissionRateBps();
        this.returnWindowDays = line.returnWindowDays();
    }

    /** The return clock starts at delivery, separately for each vendor order (guide 8.3). */
    void delivered(Instant at) {
        this.returnWindowEndsAt = at.plus(Duration.ofDays(returnWindowDays));
    }

    public UUID getVariantId() {
        return variantId;
    }

    public UUID getProductId() {
        return productId;
    }

    public String getSku() {
        return sku;
    }

    public String getProductTitle() {
        return productTitle;
    }

    public String getVariantName() {
        return variantName;
    }

    public String getImageUrl() {
        return imageUrl;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public int getQuantity() {
        return quantity;
    }

    public BigDecimal getLineTotal() {
        return lineTotal;
    }

    public BigDecimal getDiscountShare() {
        return discountShare;
    }

    public BigDecimal getNetAmount() {
        return netAmount;
    }

    public int getCommissionRateBps() {
        return commissionRateBps;
    }

    public int getReturnWindowDays() {
        return returnWindowDays;
    }

    public Instant getReturnWindowEndsAt() {
        return returnWindowEndsAt;
    }

    /** A priced line ready to be ordered. */
    public record Line(UUID variantId, UUID productId, UUID vendorId, String vendorName, String sku, String productTitle,
                       String variantName, String imageUrl, BigDecimal unitPrice, int quantity, BigDecimal discountShare,
                       int commissionRateBps, int returnWindowDays) {

        public BigDecimal lineTotal() {
            return unitPrice.multiply(BigDecimal.valueOf(quantity));
        }
    }
}
