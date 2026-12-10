package com.multivendor.marketplace.inventory.query;

import java.time.Instant;
import java.util.UUID;

public final class InventoryRows {

    private InventoryRows() {
    }

    /** A stock line as the vendor sees it; {@code available} is always physical - reserved. */
    public record StockItemRow(UUID variantId, UUID productId, String sku, int physical, int reserved, int available, int damaged,
                               int lowStockThreshold, boolean lowStock, Instant updatedAt) {
    }

    public record MovementRow(UUID id, String movementType, int physicalDelta, int reservedDelta, int damagedDelta,
                              int physicalAfter, int reservedAfter, int damagedAfter, String reason, String reference,
                              String actor, Instant createdAt, String warehouseName, String toWarehouseName) {
    }

    /** Availability for other services. */
    public record AvailabilityRow(UUID variantId, UUID vendorId, int available) {
    }
}
