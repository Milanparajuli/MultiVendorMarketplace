package com.multivendor.marketplace.inventory.warehouse;

import com.multivendor.marketplace.inventory.InventoryErrorCode;
import com.multivendor.marketplace.inventory.stock.StockService;
import com.multivendor.marketplace.inventory.web.dto.InventoryDtos.WarehouseRequest;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.vendor.VendorAccess;
import com.multivendor.marketplace.shared.persistence.UuidV7;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** A store's warehouses: list, add, edit, choose the main one, close and reopen. Needs MANAGE_INVENTORY. */
@Service
public class WarehouseService {

    public static final int MAX_WAREHOUSES = 20;

    private static final String COLUMNS = """
            w.id, w.name, w.code, w.province, w.district, w.city, w.area, w.phone, w.latitude, w.longitude, w.is_default as main, w.active,
            coalesce((select sum(ws.physical) from warehouse_stock ws where ws.warehouse_id = w.id), 0) as units,
            coalesce((select sum(ws.damaged) from warehouse_stock ws where ws.warehouse_id = w.id), 0) as damaged,
            (select count(*) from warehouse_stock ws where ws.warehouse_id = w.id and ws.physical > 0) as skus,
            w.created_at, w.updated_at
            """;

    private final JdbcClient jdbc;
    private final WarehouseStock stock;
    private final VendorAccess access;
    private final AuditTrail audit;
    private final Clock clock;
    private final TransactionTemplate tx;

    public WarehouseService(JdbcClient jdbc, WarehouseStock stock, VendorAccess access, AuditTrail audit, Clock clock,
                            PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.stock = stock;
        this.access = access;
        this.audit = audit;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /** Main warehouse first, then open ones by name, closed last. A store always has its main warehouse. */
    public List<Warehouse> list(UUID vendorId) {
        access.require(vendorId, StockService.VIEW);
        return tx.execute(status -> {
            stock.defaultWarehouse(vendorId);
            return jdbc.sql("select " + COLUMNS + " from warehouses w where w.vendor_id = :v order by w.is_default desc, w.active desc, w.name, w.id")
                    .param("v", vendorId).query(Warehouse.class).list();
        });
    }

    public Warehouse create(UUID vendorId, WarehouseRequest body) {
        access.require(vendorId, StockService.WAREHOUSES);
        return tx.execute(status -> {
            stock.defaultWarehouse(vendorId);
            long count = jdbc.sql("select count(*) from warehouses where vendor_id = :v").param("v", vendorId).query(Long.class).single();
            if (count >= MAX_WAREHOUSES) {
                throw new BusinessException(InventoryErrorCode.WAREHOUSE_LIMIT_REACHED);
            }
            requireCodeFree(vendorId, body.code(), null);
            UUID id = UuidV7.generate();
            Timestamp now = Timestamp.from(clock.instant());
            jdbc.sql("""
                            insert into warehouses (id, vendor_id, name, code, province, district, city, area, phone, latitude, longitude,
                                                    is_default, active, created_at, updated_at)
                            values (:id, :v, :name, :code, :province, :district, :city, :area, :phone, :lat, :lng, false, true, :now, :now)
                            """)
                    .paramSource(fields(body).addValue("id", id).addValue("v", vendorId).addValue("now", now)).update();
            audit.record("WAREHOUSE_CREATED", "WAREHOUSE", id, Map.of("code", body.code().toUpperCase()));
            return one(vendorId, id);
        });
    }

    public Warehouse update(UUID vendorId, UUID warehouseId, WarehouseRequest body) {
        access.require(vendorId, StockService.WAREHOUSES);
        return tx.execute(status -> {
            one(vendorId, warehouseId);
            requireCodeFree(vendorId, body.code(), warehouseId);
            jdbc.sql("""
                            update warehouses set name = :name, code = :code, province = :province, district = :district, city = :city,
                                   area = :area, phone = :phone, latitude = :lat, longitude = :lng, updated_at = :now, version = version + 1
                            where id = :id
                            """)
                    .paramSource(fields(body).addValue("now", Timestamp.from(clock.instant())).addValue("id", warehouseId)).update();
            audit.record("WAREHOUSE_UPDATED", "WAREHOUSE", warehouseId, Map.of("code", body.code().toUpperCase()));
            return one(vendorId, warehouseId);
        });
    }

    /** Restocks without a warehouse go here, and dispatches take units from here first. Must be open. */
    public Warehouse makeMain(UUID vendorId, UUID warehouseId) {
        access.require(vendorId, StockService.WAREHOUSES);
        return tx.execute(status -> {
            stock.defaultWarehouse(vendorId);
            stock.requireOpen(vendorId, warehouseId);
            jdbc.sql("update warehouses set is_default = false, updated_at = :now where vendor_id = :v and is_default and id <> :id")
                    .param("now", Timestamp.from(clock.instant())).param("v", vendorId).param("id", warehouseId).update();
            jdbc.sql("update warehouses set is_default = true, updated_at = :now where id = :id")
                    .param("now", Timestamp.from(clock.instant())).param("id", warehouseId).update();
            audit.record("WAREHOUSE_MADE_MAIN", "WAREHOUSE", warehouseId, Map.of());
            return one(vendorId, warehouseId);
        });
    }

    /** Close an empty warehouse (no units, damaged ones included) that is not the main one; or open it again. */
    public Warehouse setActive(UUID vendorId, UUID warehouseId, boolean active) {
        access.require(vendorId, StockService.WAREHOUSES);
        return tx.execute(status -> {
            Warehouse w = one(vendorId, warehouseId);
            if (!active) {
                if (w.main()) {
                    throw new BusinessException(InventoryErrorCode.DEFAULT_WAREHOUSE_REQUIRED);
                }
                if (w.units() > 0 || w.damaged() > 0) {
                    throw new BusinessException(InventoryErrorCode.WAREHOUSE_NOT_EMPTY);
                }
            }
            jdbc.sql("update warehouses set active = :a, updated_at = :now, version = version + 1 where id = :id")
                    .param("a", active).param("now", Timestamp.from(clock.instant())).param("id", warehouseId).update();
            audit.record(active ? "WAREHOUSE_OPENED" : "WAREHOUSE_CLOSED", "WAREHOUSE", warehouseId, Map.of());
            return one(vendorId, warehouseId);
        });
    }

    /** Where a variant's units are, for its store (callers check access). Warehouses holding nothing are left out. */
    @Transactional(readOnly = true)
    public List<Holding> holdings(UUID variantId) {
        return jdbc.sql("""
                        select w.id as warehouse_id, w.name, w.code, w.is_default as main, w.active, ws.physical, ws.damaged
                        from warehouse_stock ws join warehouses w on w.id = ws.warehouse_id
                        where ws.variant_id = :v and (ws.physical > 0 or ws.damaged > 0)
                        order by w.is_default desc, ws.physical desc, w.name
                        """)
                .param("v", variantId).query(Holding.class).list();
    }

    private Warehouse one(UUID vendorId, UUID id) {
        return jdbc.sql("select " + COLUMNS + " from warehouses w where w.id = :id and w.vendor_id = :v")
                .param("id", id).param("v", vendorId).query(Warehouse.class).optional()
                .orElseThrow(() -> new BusinessException(InventoryErrorCode.WAREHOUSE_NOT_FOUND));
    }

    private void requireCodeFree(UUID vendorId, String code, UUID except) {
        long taken = jdbc.sql("select count(*) from warehouses where vendor_id = :v and code = :c and id is distinct from :except")
                .param("v", vendorId).param("c", code.toUpperCase()).param("except", except).query(Long.class).single();
        if (taken > 0) {
            throw new BusinessException(InventoryErrorCode.WAREHOUSE_CODE_TAKEN);
        }
    }

    private static org.springframework.jdbc.core.namedparam.MapSqlParameterSource fields(WarehouseRequest b) {
        return new org.springframework.jdbc.core.namedparam.MapSqlParameterSource()
                .addValue("name", b.name().strip()).addValue("code", b.code().toUpperCase())
                .addValue("province", blank(b.province())).addValue("district", blank(b.district())).addValue("city", blank(b.city()))
                .addValue("area", blank(b.area())).addValue("phone", blank(b.phone()))
                .addValue("lat", b.latitude() == null || b.longitude() == null ? null : b.latitude())
                .addValue("lng", b.latitude() == null || b.longitude() == null ? null : b.longitude());
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    /** units: sellable and held units here; damaged: damaged units kept here; skus: variants with units here. */
    public record Warehouse(UUID id, String name, String code, String province, String district, String city, String area, String phone,
                            java.math.BigDecimal latitude, java.math.BigDecimal longitude, boolean main, boolean active, int units, int damaged, int skus, Instant createdAt, Instant updatedAt) {
    }

    /**
     * Where each store's parcels leave from: its main warehouse if it is on the map, otherwise its first open warehouse
     * that is. A store with no warehouse on the map is absent.
     */
    public List<PickupPoint> pickupPoints(java.util.Collection<UUID> vendorIds) {
        if (vendorIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                        select distinct on (vendor_id) vendor_id, id as warehouse_id, latitude, longitude from warehouses
                        where vendor_id in (:v) and active and latitude is not null
                        order by vendor_id, is_default desc, created_at, id""")
                .param("v", vendorIds).query(PickupPoint.class).list();
    }

    public record PickupPoint(UUID vendorId, UUID warehouseId, java.math.BigDecimal latitude, java.math.BigDecimal longitude) {
    }

    public record Holding(UUID warehouseId, String name, String code, boolean main, boolean active, int physical, int damaged) {
    }
}
