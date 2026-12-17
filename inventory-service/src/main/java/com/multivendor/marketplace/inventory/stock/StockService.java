package com.multivendor.marketplace.inventory.stock;

import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.vendor.VendorAccess;
import com.multivendor.marketplace.inventory.InventoryErrorCode;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;
import java.util.UUID;

/**
 * Stock changes made by a vendor's team: restock, correction, physical count, damage (guide 5.5-5.7).
 * Membership (MANAGE_INVENTORY) is checked with vendor-service before any transaction opens.
 */
@Service
public class StockService {

    public static final String PERMISSION = "MANAGE_INVENTORY";
    public static final String VIEW = "VIEW_INVENTORY";
    public static final String WAREHOUSES = "MANAGE_WAREHOUSES";

    private final StockLedger ledger;
    private final com.multivendor.marketplace.inventory.warehouse.WarehouseStock warehouses;
    private final VendorAccess access;
    private final JdbcClient jdbc;
    private final AuditTrail audit;
    private final TransactionTemplate tx;

    public StockService(StockLedger ledger, com.multivendor.marketplace.inventory.warehouse.WarehouseStock warehouses,
                        VendorAccess access, JdbcClient jdbc, AuditTrail audit, PlatformTransactionManager transactionManager) {
        this.ledger = ledger;
        this.warehouses = warehouses;
        this.access = access;
        this.jdbc = jdbc;
        this.audit = audit;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /**
     * A vendor's stock change. {@code quantity}: units for RESTOCK/DAMAGE, signed delta for ADJUSTMENT, counted total
     * for COUNT. With a warehouse, the change happens there (a COUNT is then that warehouse's count); without, in the
     * store's main warehouse (decreases are taken from the main warehouse first, then the fullest).
     */
    public StockLevels move(UUID vendorId, UUID variantId, MovementType type, int quantity, String reason, UUID warehouseId) {
        UUID actor = access.require(vendorId, PERMISSION);
        return tx.execute(status -> {
            StockLevels before = ownItem(vendorId, variantId);
            if (warehouseId != null) {
                warehouses.requireOpen(vendorId, warehouseId);
            }
            String cleanReason = reason == null || reason.isBlank() ? null : reason.strip();
            String by = actor.toString();
            StockLevels after = switch (type) {
                case RESTOCK -> ledger.record(before, positive(quantity), 0, 0, type, cleanReason, null, by, warehouseId);
                case ADJUSTMENT -> {
                    if (quantity == 0) {
                        throw BusinessException.invalidField("quantity", "NonZero", "must not be zero for an adjustment");
                    }
                    yield ledger.record(before, quantity, 0, 0, type, cleanReason, null, by, warehouseId);
                }
                case COUNT -> {
                    if (quantity < 0) {
                        throw BusinessException.invalidField("quantity", "Min", "must be 0 or greater");
                    }
                    int counted = warehouseId == null ? before.physical() : warehouses.physical(warehouseId, variantId);
                    yield ledger.record(before, quantity - counted, 0, 0, type, cleanReason, null, by, warehouseId);
                }
                case DAMAGE -> ledger.record(before, -positive(quantity), 0, positive(quantity), type, cleanReason, null, by, warehouseId);
                case DAMAGE_DISPOSED -> ledger.record(before, 0, 0, -damagedUnits(before, quantity), type, cleanReason, null, by, warehouseId);
                case DAMAGE_REPAIRED -> {
                    int units = damagedUnits(before, quantity);
                    yield ledger.record(before, units, 0, -units, type, cleanReason, null, by, warehouseId);
                }
                default -> throw BusinessException.invalidField("type", "VendorMovement",
                        "must be one of RESTOCK, ADJUSTMENT, COUNT, DAMAGE, DAMAGE_DISPOSED, DAMAGE_REPAIRED");
            };
            audit.record("STOCK_" + type.name(), "STOCK_ITEM", variantId, Map.of("quantity", quantity,
                    "physicalAfter", after.physical(), "reason", cleanReason == null ? "" : cleanReason));
            return after;
        });
    }

    private static int damagedUnits(StockLevels item, int quantity) {
        if (quantity > item.damaged()) {
            throw BusinessException.invalidField("quantity", "Max", "only " + item.damaged() + " units are damaged");
        }
        return positive(quantity);
    }

    /** Moves units between two of the store's open warehouses; what can be sold does not change. */
    public StockLevels transfer(UUID vendorId, UUID variantId, UUID from, UUID to, int quantity, String reason) {
        UUID actor = access.require(vendorId, PERMISSION);
        if (from.equals(to)) {
            throw new BusinessException(InventoryErrorCode.SAME_WAREHOUSE);
        }
        return tx.execute(status -> {
            StockLevels item = ownItem(vendorId, variantId);
            warehouses.requireOpen(vendorId, from);
            warehouses.requireOpen(vendorId, to);
            String cleanReason = reason == null || reason.isBlank() ? null : reason.strip();
            ledger.transfer(item, from, to, positive(quantity), cleanReason, actor.toString());
            audit.record("STOCK_TRANSFER", "STOCK_ITEM", variantId, Map.of("quantity", quantity, "from", from.toString(), "to", to.toString()));
            return item;
        });
    }

    public StockLevels setThreshold(UUID vendorId, UUID variantId, int threshold) {
        access.require(vendorId, PERMISSION);
        return tx.execute(status -> {
            StockLevels before = ownItem(vendorId, variantId);
            jdbc.sql("update stock_items set low_stock_threshold = :t, updated_at = now(), version = version + 1 where variant_id = :id")
                    .param("t", threshold).param("id", variantId).update();
            audit.record("STOCK_THRESHOLD_SET", "STOCK_ITEM", variantId, Map.of("from", before.lowStockThreshold(), "to", threshold));
            return new StockLevels(before.variantId(), before.productId(), before.vendorId(), before.sku(), before.physical(),
                    before.reserved(), before.damaged(), threshold);
        });
    }

    private StockLevels ownItem(UUID vendorId, UUID variantId) {
        StockLevels levels = ledger.lockOne(variantId);
        if (!levels.vendorId().equals(vendorId)) {
            throw new BusinessException(InventoryErrorCode.STOCK_ITEM_NOT_FOUND);
        }
        return levels;
    }

    private static int positive(int quantity) {
        if (quantity <= 0) {
            throw BusinessException.invalidField("quantity", "Positive", "must be greater than 0");
        }
        return quantity;
    }
}
