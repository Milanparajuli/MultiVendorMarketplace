package com.multivendor.marketplace.inventory.event;

import com.multivendor.marketplace.inventory.stock.MovementType;
import com.multivendor.marketplace.inventory.stock.StockLedger;
import com.multivendor.marketplace.inventory.stock.StockLevels;
import com.multivendor.marketplace.inventory.warehouse.WarehouseStock;
import com.multivendor.marketplace.shared.kernel.event.EventEnvelope;
import com.multivendor.marketplace.shared.persistence.event.EventHandler;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Opening stock from a catalogue bulk import: a RESTOCK movement per item and warehouse, all in one transaction. The
 * warehouse is named by its code or its name ("MAIN" is the store's main warehouse); one the store does not have, or a closed
 * warehouse, books to the main warehouse and says so in the reason. Should an item's stock record not exist yet
 * (its catalog.variant-created not handled yet), the whole event fails and is delivered again later. Received once
 * (inbox), so never counted twice.
 */
@Component
public class StockImportedHandler implements EventHandler {

    private final JsonMapper json;
    private final JdbcClient jdbc;
    private final StockLedger ledger;
    private final WarehouseStock warehouses;

    public StockImportedHandler(JsonMapper json, JdbcClient jdbc, StockLedger ledger, WarehouseStock warehouses) {
        this.json = json;
        this.jdbc = jdbc;
        this.ledger = ledger;
        this.warehouses = warehouses;
    }

    @Override
    public String source() {
        return "catalog-service";
    }

    @Override
    public String eventType() {
        return "catalog.stock-imported";
    }

    @Override
    public void handle(EventEnvelope event) {
        StockImported imported = json.treeToValue(event.payload(), StockImported.class);
        UUID main = warehouses.defaultWarehouse(imported.vendorId());
        Map<String, UUID> byCode = new HashMap<>();
        // By the store's own words: a warehouse's code, else its name (spaces collapsed); codes win over names.
        var open = jdbc.sql("select upper(code) as code, upper(regexp_replace(trim(name), '\\s+', ' ', 'g')) as name, id from warehouses"
                        + " where vendor_id = :v and active").param("v", imported.vendorId())
                .query((rs, n) -> new String[]{rs.getString("code"), rs.getString("name"), rs.getString("id")}).list();
        open.forEach(w -> byCode.putIfAbsent(w[1], UUID.fromString(w[2])));
        open.forEach(w -> byCode.put(w[0], UUID.fromString(w[2])));
        Map<UUID, StockLevels> items = new HashMap<>(ledger.lock(imported.lines().stream().map(StockLine::variantId).distinct().toList()));
        String reference = "import:" + imported.importId();
        for (StockLine line : imported.lines()) {
            StockLevels before = items.get(line.variantId());
            if (before == null || !before.vendorId().equals(imported.vendorId())) {
                throw new IllegalStateException("Stock record for " + line.variantId() + " is not there yet; retry later");
            }
            String code = line.warehouseCode().toUpperCase(java.util.Locale.ROOT);
            UUID warehouse = "MAIN".equals(code) ? main : byCode.get(code);
            String reason = "Opening stock (bulk import)";
            if (warehouse == null) {
                warehouse = main;
                reason += "; warehouse '" + line.warehouseCode() + "' not found, booked to the main warehouse";
            }
            StockLevels after = ledger.record(before, line.quantity(), 0, 0, MovementType.RESTOCK, reason, reference, imported.actor(), warehouse);
            items.put(line.variantId(), after);
        }
    }

    record StockImported(UUID importId, UUID vendorId, String actor, List<StockLine> lines) {
    }

    record StockLine(UUID variantId, String warehouseCode, int quantity) {
    }
}
