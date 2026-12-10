package com.multivendor.marketplace.transfer.client;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

import java.util.List;
import java.util.UUID;

/** inventory-service's stock moves for transfers (scope inventory.transfer). Writes are idempotent on the transfer number. */
@HttpExchange("/internal/v1/transfers")
public interface InventoryClient {

    /** Both warehouses are the store's and open, every variant is the store's; with names, SKUs and units at the source. */
    @PostExchange("/check")
    ApiResponse<Check> check(@RequestBody CheckRequest request);

    /** Takes every line out of the source warehouse, or none (409 TRANSFER_STOCK_SHORT names the short lines). */
    @PostExchange("/{reference}/dispatch")
    ApiResponse<List<Object>> dispatch(@PathVariable String reference, @RequestBody DispatchRequest request);

    /** Books good units into the destination and damaged ones as damaged there; never more than was sent. */
    @PostExchange("/{reference}/receive")
    ApiResponse<List<Object>> receive(@PathVariable String reference, @RequestBody ReceiveRequest request);

    record CheckRequest(UUID vendorId, UUID fromWarehouseId, UUID toWarehouseId, List<UUID> variantIds) {
    }

    record Warehouse(UUID id, String name, String code) {
    }

    record Item(UUID variantId, UUID productId, String sku, int atSource, int canSend) {
    }

    record Check(Warehouse from, Warehouse to, List<Item> items) {
    }

    record Line(UUID variantId, int quantity) {
    }

    record DispatchRequest(UUID vendorId, UUID fromWarehouseId, UUID toWarehouseId, UUID actorId, String note, List<Line> lines) {
    }

    record Arrival(UUID variantId, int received, int damaged) {
    }

    record ReceiveRequest(UUID vendorId, UUID toWarehouseId, UUID actorId, String note, List<Arrival> lines) {
    }
}
