package com.multivendor.marketplace.inventory.warehouse;

import com.multivendor.marketplace.inventory.InventoryErrorCode;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.persistence.UuidV7;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

/**
 * Keeps the per-warehouse numbers in step with a variant's totals. Called by the ledger while it holds the variant's
 * stock row locked, so changes to one variant's warehouses are serialised by that lock.
 */
@Component
public class WarehouseStock {

    private final JdbcClient jdbc;
    private final Clock clock;

    public WarehouseStock(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** The store's main warehouse, created ("Main warehouse") the first time it is needed. */
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID defaultWarehouse(UUID vendorId) {
        jdbc.sql("select pg_advisory_xact_lock(hashtextextended(:key, 0))").param("key", "warehouses:" + vendorId).query((rs, n) -> 1).single();
        return jdbc.sql("select id from warehouses where vendor_id = :v and is_default").param("v", vendorId).query(UUID.class).optional()
                .orElseGet(() -> {
                    UUID id = UuidV7.generate();
                    Timestamp now = Timestamp.from(clock.instant());
                    jdbc.sql("""
                                    insert into warehouses (id, vendor_id, name, code, is_default, active, created_at, updated_at)
                                    values (:id, :v, 'Main warehouse', :code, true, true, :now, :now)
                                    """)
                            .param("id", id).param("v", vendorId).param("now", now)
                            .param("code", codeFree(vendorId, "MAIN") ? "MAIN" : "MAIN-" + id.toString().substring(0, 4).toUpperCase())
                            .update();
                    return id;
                });
    }

    /** One of the store's open warehouses, or WAREHOUSE_NOT_FOUND / WAREHOUSE_INACTIVE. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void requireOpen(UUID vendorId, UUID warehouseId) {
        Boolean active = jdbc.sql("select active from warehouses where id = :id and vendor_id = :v")
                .param("id", warehouseId).param("v", vendorId).query(Boolean.class).optional()
                .orElseThrow(() -> new BusinessException(InventoryErrorCode.WAREHOUSE_NOT_FOUND));
        if (!active) {
            throw new BusinessException(InventoryErrorCode.WAREHOUSE_INACTIVE);
        }
    }

    /** Units of a variant in one warehouse. */
    @Transactional(propagation = Propagation.MANDATORY)
    public int physical(UUID warehouseId, UUID variantId) {
        return jdbc.sql("select physical from warehouse_stock where warehouse_id = :w and variant_id = :v")
                .param("w", warehouseId).param("v", variantId).query(Integer.class).optional().orElse(0);
    }

    /**
     * Applies a change of the totals to the warehouses and returns the warehouse it was booked to (null when a
     * decrease was spread over several). A named warehouse takes the whole change. Otherwise an increase goes to
     * the main warehouse, and a decrease comes from the main warehouse first, then from the fullest.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID apply(UUID vendorId, UUID variantId, int physicalDelta, int damagedDelta, UUID warehouseId) {
        if (physicalDelta == 0 && damagedDelta == 0) {
            return warehouseId;
        }
        if (warehouseId != null) {
            change(warehouseId, variantId, physicalDelta, damagedDelta);
            return warehouseId;
        }
        if (damagedDelta < 0) {
            return clearDamaged(variantId, -damagedDelta, physicalDelta > 0);
        }
        UUID main = defaultWarehouse(vendorId);
        if (physicalDelta >= 0) {
            change(main, variantId, physicalDelta, damagedDelta);
            return main;
        }
        // Spread a decrease; damaged units (if any) are booked where the units were taken.
        List<Holding> holdings = jdbc.sql("""
                        select ws.warehouse_id, ws.physical from warehouse_stock ws join warehouses w on w.id = ws.warehouse_id
                        where ws.variant_id = :v and ws.physical > 0 order by w.is_default desc, ws.physical desc, w.id
                        """)
                .param("v", variantId).query((rs, n) -> new Holding(rs.getObject(1, UUID.class), rs.getInt(2))).list();
        int left = -physicalDelta;
        UUID first = null;
        int warehousesUsed = 0;
        for (Holding h : holdings) {
            if (left == 0) {
                break;
            }
            int take = Math.min(left, h.physical());
            change(h.warehouseId(), variantId, -take, first == null ? damagedDelta : 0);
            first = first == null ? h.warehouseId() : first;
            warehousesUsed++;
            left -= take;
        }
        if (left > 0) {
            // The totals said the units exist, so the warehouses must hold them; anything else is a logic error.
            throw new IllegalStateException("Warehouses of " + variantId + " hold fewer units than its total");
        }
        return warehousesUsed == 1 ? first : null;
    }

    /** Takes damaged units from the warehouses that hold them; repaired ones go back on the same shelf. */
    private UUID clearDamaged(UUID variantId, int units, boolean repaired) {
        List<Holding> holdings = jdbc.sql("""
                        select warehouse_id, damaged from warehouse_stock where variant_id = :v and damaged > 0
                        order by damaged desc, warehouse_id
                        """)
                .param("v", variantId).query((rs, n) -> new Holding(rs.getObject(1, UUID.class), rs.getInt(2))).list();
        int left = units;
        int used = 0;
        for (Holding h : holdings) {
            if (left == 0) {
                break;
            }
            int take = Math.min(left, h.physical());
            change(h.warehouseId(), variantId, repaired ? take : 0, -take);
            used++;
            left -= take;
        }
        if (left > 0) {
            throw new IllegalStateException("Warehouses of " + variantId + " hold fewer damaged units than its total");
        }
        return used == 1 ? holdings.getFirst().warehouseId() : null;
    }

    /** Moves units between two of the store's warehouses. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void transfer(UUID variantId, UUID from, UUID to, int quantity) {
        change(from, variantId, -quantity, 0);
        change(to, variantId, quantity, 0);
    }

    private void change(UUID warehouseId, UUID variantId, int physicalDelta, int damagedDelta) {
        Timestamp now = Timestamp.from(clock.instant());
        jdbc.sql("""
                        insert into warehouse_stock (warehouse_id, variant_id, physical, damaged, updated_at)
                        values (:w, :v, 0, 0, :now) on conflict do nothing
                        """)
                .param("w", warehouseId).param("v", variantId).param("now", now).update();
        int updated = jdbc.sql("""
                        update warehouse_stock set physical = physical + :pd, damaged = damaged + :dd, updated_at = :now
                        where warehouse_id = :w and variant_id = :v and physical + :pd >= 0 and damaged + :dd >= 0
                        """)
                .param("pd", physicalDelta).param("dd", damagedDelta).param("now", now)
                .param("w", warehouseId).param("v", variantId).update();
        if (updated == 0) {
            throw new BusinessException(InventoryErrorCode.WAREHOUSE_STOCK_SHORT);
        }
    }

    private boolean codeFree(UUID vendorId, String code) {
        return jdbc.sql("select count(*) from warehouses where vendor_id = :v and code = :c").param("v", vendorId).param("c", code)
                .query(Long.class).single() == 0;
    }

    private record Holding(UUID warehouseId, int physical) {
    }
}
