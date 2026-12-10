package com.multivendor.marketplace.inventory.warehouse;

import com.multivendor.marketplace.inventory.InventoryErrorCode;
import com.multivendor.marketplace.inventory.stock.MovementType;
import com.multivendor.marketplace.inventory.stock.StockLedger;
import com.multivendor.marketplace.inventory.stock.StockLevels;
import com.multivendor.marketplace.shared.kernel.api.ApiFieldError;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Stock side of transfer-service's transfers between a store's warehouses. Dispatch takes the units out of the
 * source warehouse (they are not sellable while in transit); receipt books what arrived into the destination,
 * damaged units as damaged. Each call is all lines or none and idempotent on the transfer number: a retry with the
 * same lines returns the current levels, different lines are refused. A receipt never adds more than was sent.
 */
@Service
public class WarehouseTransferService {

    private final StockLedger ledger;
    private final WarehouseStock warehouses;
    private final JdbcClient jdbc;
    private final AuditTrail audit;
    private final TransactionTemplate tx;
    private final TransactionTemplate readTx;

    public WarehouseTransferService(StockLedger ledger, WarehouseStock warehouses, JdbcClient jdbc, AuditTrail audit,
                                    PlatformTransactionManager transactionManager) {
        this.ledger = ledger;
        this.warehouses = warehouses;
        this.jdbc = jdbc;
        this.audit = audit;
        this.tx = new TransactionTemplate(transactionManager);
        this.readTx = new TransactionTemplate(transactionManager);
        this.readTx.setReadOnly(true);
    }

    /** Both warehouses are the store's and open, every variant is the store's; with what each holds at the source. */
    public Check check(UUID vendorId, UUID from, UUID to, List<UUID> variantIds) {
        requireDistinct(from, to);
        return readTx.execute(status -> {
            warehouses.requireOpen(vendorId, from);
            warehouses.requireOpen(vendorId, to);
            List<Item> items = jdbc.sql("""
                            select s.variant_id, s.product_id, s.sku, coalesce(ws.physical, 0) as at_source,
                                   least(coalesce(ws.physical, 0), s.physical - s.reserved) as can_send
                            from stock_items s left join warehouse_stock ws on ws.variant_id = s.variant_id and ws.warehouse_id = :w
                            where s.vendor_id = :v and s.variant_id in (:ids)
                            """)
                    .param("w", from).param("v", vendorId).param("ids", variantIds).query(Item.class).list();
            if (items.size() != new LinkedHashSet<>(variantIds).size()) {
                throw new BusinessException(InventoryErrorCode.STOCK_ITEM_NOT_FOUND);
            }
            return new Check(warehouse(from), warehouse(to), items);
        });
    }

    /** Takes every line out of the source warehouse, or none (TRANSFER_STOCK_SHORT names each short line). */
    public List<StockLevels> dispatch(String reference, UUID vendorId, UUID from, UUID to, Map<UUID, Integer> lines,
                                      String note, String actor) {
        requireDistinct(from, to);
        try {
            return tx.execute(status -> {
                warehouses.requireOpen(vendorId, from);
                warehouses.requireOpen(vendorId, to);
                Map<UUID, StockLevels> items = lockOwn(vendorId, lines.keySet());
                Map<UUID, Arrival> booked = booked(reference, vendorId, MovementType.TRANSFER_OUT);
                if (!booked.isEmpty()) {
                    Map<UUID, Arrival> asked = new HashMap<>();
                    lines.forEach((v, q) -> asked.put(v, new Arrival(q, 0)));
                    return replay(booked, asked, items);
                }
                List<ApiFieldError> short_ = new ArrayList<>();
                int i = 0;
                for (Map.Entry<UUID, Integer> line : lines.entrySet()) {
                    StockLevels item = items.get(line.getKey());
                    int canSend = Math.min(warehouses.physical(from, item.variantId()), item.physical() - item.reserved());
                    if (line.getValue() > canSend) {
                        short_.add(new ApiFieldError("lines[" + i + "].quantity", "Short",
                                item.sku() + ": only " + Math.max(canSend, 0) + " can be sent from this warehouse"));
                    }
                    i++;
                }
                if (!short_.isEmpty()) {
                    throw new BusinessException(InventoryErrorCode.TRANSFER_STOCK_SHORT,
                            InventoryErrorCode.TRANSFER_STOCK_SHORT.defaultMessage(), short_);
                }
                List<StockLevels> after = new ArrayList<>();
                lines.forEach((variantId, quantity) -> after.add(ledger.record(items.get(variantId), -quantity, 0, 0,
                        MovementType.TRANSFER_OUT, note, reference, actor, from)));
                audit.recordAs(actor, "TRANSFER_DISPATCHED", "TRANSFER", reference, Map.of("from", from.toString(), "to", to.toString(),
                        "lines", lines.size(), "units", lines.values().stream().mapToInt(Integer::intValue).sum()));
                return after;
            });
        } catch (DuplicateKeyException ex) {
            // The same dispatch committed in parallel: it is done.
            return tx.execute(status -> List.copyOf(lockOwn(vendorId, lines.keySet()).values()));
        }
    }

    /** Books what arrived into the destination: received units are sellable, damaged ones are recorded as damaged. */
    public List<StockLevels> receive(String reference, UUID vendorId, UUID to, Map<UUID, Arrival> lines, String note, String actor) {
        try {
            return tx.execute(status -> {
                warehouses.requireOpen(vendorId, to);
                Map<UUID, StockLevels> items = lockOwn(vendorId, lines.keySet());
                Map<UUID, Arrival> sent = booked(reference, vendorId, MovementType.TRANSFER_OUT);
                if (sent.isEmpty()) {
                    throw new BusinessException(InventoryErrorCode.TRANSFER_NOT_DISPATCHED);
                }
                int i = 0;
                for (Map.Entry<UUID, Arrival> line : lines.entrySet()) {
                    Arrival out = sent.get(line.getKey());
                    if (line.getValue().total() > (out == null ? 0 : out.received())) {
                        throw new BusinessException(InventoryErrorCode.TRANSFER_RECEIPT_EXCEEDS_SENT,
                                InventoryErrorCode.TRANSFER_RECEIPT_EXCEEDS_SENT.defaultMessage(),
                                List.of(new ApiFieldError("lines[" + i + "].received", "Max", "must not exceed the units sent")));
                    }
                    i++;
                }
                Map<UUID, Arrival> arrived = booked(reference, vendorId, MovementType.TRANSFER_IN);
                if (!arrived.isEmpty()) {
                    Map<UUID, Arrival> asked = new HashMap<>(lines);
                    asked.values().removeIf(a -> a.total() == 0);
                    return replay(arrived, asked, items);
                }
                List<StockLevels> after = new ArrayList<>();
                lines.forEach((variantId, a) -> after.add(a.total() == 0 ? items.get(variantId)
                        : ledger.record(items.get(variantId), a.received(), 0, a.damaged(), MovementType.TRANSFER_IN, note, reference, actor, to)));
                audit.recordAs(actor, "TRANSFER_RECEIVED", "TRANSFER", reference, Map.of("to", to.toString(),
                        "received", lines.values().stream().mapToInt(Arrival::received).sum(),
                        "damaged", lines.values().stream().mapToInt(Arrival::damaged).sum()));
                return after;
            });
        } catch (DuplicateKeyException ex) {
            return tx.execute(status -> List.copyOf(lockOwn(vendorId, lines.keySet()).values()));
        }
    }

    private Map<UUID, StockLevels> lockOwn(UUID vendorId, java.util.Set<UUID> variantIds) {
        Map<UUID, StockLevels> items = ledger.lock(variantIds);
        if (items.size() != variantIds.size() || items.values().stream().anyMatch(s -> !s.vendorId().equals(vendorId))) {
            throw new BusinessException(InventoryErrorCode.STOCK_ITEM_NOT_FOUND);
        }
        return items;
    }

    /** Per variant, what this transfer already booked in one direction: units (sent or received) and damaged units. */
    private Map<UUID, Arrival> booked(String reference, UUID vendorId, MovementType type) {
        Map<UUID, Arrival> units = new HashMap<>();
        jdbc.sql("""
                        select variant_id, abs(physical_delta), damaged_delta from stock_movements
                        where reference = :r and vendor_id = :v and movement_type = :t
                        """)
                .param("r", reference).param("v", vendorId).param("t", type.name())
                .query((rs, n) -> units.put(rs.getObject(1, UUID.class), new Arrival(rs.getInt(2), rs.getInt(3)))).list();
        return units;
    }

    private static List<StockLevels> replay(Map<UUID, Arrival> booked, Map<UUID, Arrival> asked, Map<UUID, StockLevels> items) {
        if (!booked.equals(asked)) {
            throw new BusinessException(InventoryErrorCode.TRANSFER_REFERENCE_CONFLICT);
        }
        return List.copyOf(items.values());
    }

    private WarehouseRef warehouse(UUID id) {
        return jdbc.sql("select id, name, code from warehouses where id = :id").param("id", id).query(WarehouseRef.class).single();
    }

    private static void requireDistinct(UUID from, UUID to) {
        if (from.equals(to)) {
            throw new BusinessException(InventoryErrorCode.SAME_WAREHOUSE);
        }
    }

    /** received: units in good condition; damaged: units that arrived damaged. The rest of what was sent is lost. */
    public record Arrival(int received, int damaged) {
        int total() {
            return received + damaged;
        }
    }

    public record WarehouseRef(UUID id, String name, String code) {
    }

    /** atSource: units in the source warehouse; canSend: of those, how many are not held for orders. */
    public record Item(UUID variantId, UUID productId, String sku, int atSource, int canSend) {
    }

    public record Check(WarehouseRef from, WarehouseRef to, List<Item> items) {
    }
}
