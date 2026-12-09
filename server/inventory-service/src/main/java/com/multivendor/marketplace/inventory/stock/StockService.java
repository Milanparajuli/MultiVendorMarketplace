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

    private final StockLedger ledger;
    private final VendorAccess access;
    private final JdbcClient jdbc;
    private final AuditTrail audit;
    private final TransactionTemplate tx;

    public StockService(StockLedger ledger, VendorAccess access, JdbcClient jdbc, AuditTrail audit,
                        PlatformTransactionManager transactionManager) {
        this.ledger = ledger;
        this.access = access;
        this.jdbc = jdbc;
        this.audit = audit;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /** A vendor's stock change. {@code quantity}: units for RESTOCK/DAMAGE, signed delta for ADJUSTMENT, counted total for COUNT. */
    public StockLevels move(UUID vendorId, UUID variantId, MovementType type, int quantity, String reason) {
        UUID actor = access.require(vendorId, PERMISSION);
        return tx.execute(status -> {
            StockLevels before = ownItem(vendorId, variantId);
            String cleanReason = reason == null || reason.isBlank() ? null : reason.strip();
            StockLevels after = switch (type) {
                case RESTOCK -> ledger.record(before, positive(quantity), 0, 0, type, cleanReason, null, actor.toString());
                case ADJUSTMENT -> {
                    if (quantity == 0) {
                        throw BusinessException.invalidField("quantity", "NonZero", "must not be zero for an adjustment");
                    }
                    yield ledger.record(before, quantity, 0, 0, type, cleanReason, null, actor.toString());
                }
                case COUNT -> {
                    if (quantity < 0) {
                        throw BusinessException.invalidField("quantity", "Min", "must be 0 or greater");
                    }
                    yield ledger.record(before, quantity - before.physical(), 0, 0, type, cleanReason, null, actor.toString());
                }
                case DAMAGE -> ledger.record(before, -positive(quantity), 0, positive(quantity), type, cleanReason, null, actor.toString());
                default -> throw BusinessException.invalidField("type", "VendorMovement",
                        "must be one of RESTOCK, ADJUSTMENT, COUNT, DAMAGE");
            };
            audit.record("STOCK_" + type.name(), "STOCK_ITEM", variantId, Map.of("quantity", quantity,
                    "physicalAfter", after.physical(), "reason", cleanReason == null ? "" : cleanReason));
            return after;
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
