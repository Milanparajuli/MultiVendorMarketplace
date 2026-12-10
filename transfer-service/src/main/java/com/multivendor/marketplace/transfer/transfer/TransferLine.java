package com.multivendor.marketplace.transfer.transfer;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.util.UUID;

/**
 * One variant on a transfer. sku and productId are copied from inventory when the line is added. received and damaged
 * are null until the receipt; quantity - received - damaged is what went missing on the way.
 */
@Embeddable
public class TransferLine {

    @Column(name = "variant_id", nullable = false)
    private UUID variantId;

    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Column(nullable = false, length = 64)
    private String sku;

    @Column(nullable = false)
    private int quantity;

    @Column
    private Integer received;

    @Column
    private Integer damaged;

    protected TransferLine() {
    }

    public TransferLine(UUID variantId, UUID productId, String sku, int quantity) {
        this.variantId = variantId;
        this.productId = productId;
        this.sku = sku;
        this.quantity = quantity;
    }

    void arrived(int received, int damaged) {
        this.received = received;
        this.damaged = damaged;
    }

    void clearArrival() {
        this.received = null;
        this.damaged = null;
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

    public int getQuantity() {
        return quantity;
    }

    public Integer getReceived() {
        return received;
    }

    public Integer getDamaged() {
        return damaged;
    }

    /** Units that did not arrive; null before the receipt. */
    public Integer getMissing() {
        return received == null ? null : quantity - received - damaged;
    }
}
