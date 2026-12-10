package com.multivendor.marketplace.inventory.stock;

import com.multivendor.marketplace.shared.persistence.UuidV7;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.inventory.InventoryErrorCode;
import com.multivendor.marketplace.inventory.event.InventoryEvents;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The only code that changes stock numbers. Rows are locked ({@code FOR UPDATE}, always in variant-id order so
 * concurrent orders cannot deadlock), checked, updated, and every change is written to the movement history in
 * the same transaction. Counters are updated with SQL rather than entities so a lock is held for the shortest
 * possible time and two orders for the last unit are strictly serialized (guide 5.4).
 */
@Component
public class StockLedger {

    private final JdbcClient jdbc;
    private final InventoryEvents events;
    private final com.multivendor.marketplace.inventory.warehouse.WarehouseStock warehouses;
    private final Clock clock;

    public StockLedger(JdbcClient jdbc, InventoryEvents events, com.multivendor.marketplace.inventory.warehouse.WarehouseStock warehouses, Clock clock) {
        this.jdbc = jdbc;
        this.events = events;
        this.warehouses = warehouses;
        this.clock = clock;
    }

    /** Locks the rows, in id order. Missing ids are simply absent from the result. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<UUID, StockLevels> lock(Collection<UUID> variantIds) {
        if (variantIds.isEmpty()) {
            return Map.of();
        }
        return jdbc.sql("""
                        select variant_id, product_id, vendor_id, sku, physical, reserved, damaged, low_stock_threshold
                        from stock_items where variant_id in (:ids) order by variant_id for update
                        """)
                .param("ids", List.copyOf(variantIds))
                .query((rs, n) -> new StockLevels(rs.getObject("variant_id", UUID.class), rs.getObject("product_id", UUID.class),
                        rs.getObject("vendor_id", UUID.class), rs.getString("sku"), rs.getInt("physical"), rs.getInt("reserved"),
                        rs.getInt("damaged"), rs.getInt("low_stock_threshold")))
                .list().stream().collect(Collectors.toMap(StockLevels::variantId, Function.identity()));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public StockLevels lockOne(UUID variantId) {
        StockLevels levels = lock(List.of(variantId)).get(variantId);
        if (levels == null) {
            throw new BusinessException(InventoryErrorCode.STOCK_ITEM_NOT_FOUND);
        }
        return levels;
    }

    /**
     * Writes new levels for a locked row and records why.
     *
     * @return the levels after the change
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public StockLevels record(StockLevels before, int physicalDelta, int reservedDelta, int damagedDelta, MovementType type,
                              String reason, String reference, String actor) {
        return record(before, physicalDelta, reservedDelta, damagedDelta, type, reason, reference, actor, null);
    }

    /**
     * As above, booked to a named warehouse of the store; with null, the warehouses are chosen as
     * {@link com.multivendor.marketplace.inventory.warehouse.WarehouseStock#apply} describes.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public StockLevels record(StockLevels before, int physicalDelta, int reservedDelta, int damagedDelta, MovementType type,
                              String reason, String reference, String actor, UUID warehouseId) {
        if (type.requiresReason() && (reason == null || reason.isBlank())) {
            throw new BusinessException(InventoryErrorCode.REASON_REQUIRED);
        }
        StockLevels after = before.with(before.physical() + physicalDelta, before.reserved() + reservedDelta,
                before.damaged() + damagedDelta);
        if (after.reserved() > after.physical() && physicalDelta < 0) {
            throw new BusinessException(InventoryErrorCode.BELOW_RESERVED);
        }
        if (after.physical() < 0 || after.reserved() < 0 || after.damaged() < 0 || after.reserved() > after.physical()) {
            // Callers check first; reaching this means a logic error, and the database would refuse it anyway.
            throw new IllegalStateException("Stock for " + before.variantId() + " would become inconsistent: " + after);
        }
        UUID bookedTo = warehouses.apply(before.vendorId(), before.variantId(), physicalDelta, damagedDelta, warehouseId);
        Instant now = clock.instant();
        jdbc.sql("""
                        update stock_items set physical = :physical, reserved = :reserved, damaged = :damaged,
                               updated_at = :now, version = version + 1
                        where variant_id = :id
                        """)
                .param("physical", after.physical()).param("reserved", after.reserved()).param("damaged", after.damaged())
                .param("now", Timestamp.from(now)).param("id", before.variantId())
                .update();
        jdbc.sql("""
                        insert into stock_movements (id, variant_id, vendor_id, movement_type, physical_delta, reserved_delta,
                            damaged_delta, physical_after, reserved_after, damaged_after, reason, reference, actor, created_at, warehouse_id)
                        values (:id, :variantId, :vendorId, :type, :pd, :rd, :dd, :pa, :ra, :da, :reason, :reference, :actor, :now, :warehouse)
                        """)
                .param("warehouse", bookedTo)
                .param("id", UuidV7.generate()).param("variantId", before.variantId()).param("vendorId", before.vendorId())
                .param("type", type.name()).param("pd", physicalDelta).param("rd", reservedDelta).param("dd", damagedDelta)
                .param("pa", after.physical()).param("ra", after.reserved()).param("da", after.damaged())
                .param("reason", reason).param("reference", reference).param("actor", actor).param("now", Timestamp.from(now))
                .update();
        events.stockChanged(before, after);
        return after;
    }

    /** Moves units of a locked variant between two of its store's warehouses and records it; totals stay the same. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void transfer(StockLevels item, UUID from, UUID to, int quantity, String reason, String actor) {
        warehouses.transfer(item.variantId(), from, to, quantity);
        jdbc.sql("""
                        insert into stock_movements (id, variant_id, vendor_id, movement_type, physical_delta, reserved_delta,
                            damaged_delta, physical_after, reserved_after, damaged_after, reason, reference, actor, created_at,
                            warehouse_id, to_warehouse_id)
                        values (:id, :variantId, :vendorId, 'TRANSFER', 0, 0, 0, :pa, :ra, :da, :reason, null, :actor, :now, :from, :to)
                        """)
                .param("id", UuidV7.generate()).param("variantId", item.variantId()).param("vendorId", item.vendorId())
                .param("pa", item.physical()).param("ra", item.reserved()).param("da", item.damaged())
                .param("reason", reason).param("actor", actor).param("now", Timestamp.from(clock.instant()))
                .param("from", from).param("to", to).update();
    }
}
