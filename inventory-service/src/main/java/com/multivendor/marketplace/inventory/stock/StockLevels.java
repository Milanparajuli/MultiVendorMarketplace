package com.multivendor.marketplace.inventory.stock;

import java.util.UUID;

/** A stock row as locked for an update. */
public record StockLevels(UUID variantId, UUID productId, UUID vendorId, String sku, int physical, int reserved, int damaged,
                          int lowStockThreshold) {

    public int available() {
        return physical - reserved;
    }

    public StockLevels with(int newPhysical, int newReserved, int newDamaged) {
        return new StockLevels(variantId, productId, vendorId, sku, newPhysical, newReserved, newDamaged, lowStockThreshold);
    }
}
