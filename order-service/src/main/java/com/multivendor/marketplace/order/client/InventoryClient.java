package com.multivendor.marketplace.order.client;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** inventory-service's stock API (scopes inventory.reserve and inventory.read). */
@HttpExchange("/internal/v1")
public interface InventoryClient {

    /** All lines or none; idempotent on reference. */
    @PostExchange("/reservations")
    ApiResponse<Object> reserve(@RequestBody ReserveRequest request);

    /** Holds the stock until {@code until}; never shortens a hold. 409 RESERVATION_EXPIRED once it has ended. */
    default ApiResponse<Object> extend(String reference, ExtendRequest request) {
        return extendHold(new ExtendHold(reference, request.until()));
    }

    /** The reference travels in the body: order numbers contain "/" (2083/84-000123). */
    @PostExchange("/reservations/extend")
    ApiResponse<Object> extendHold(@RequestBody ExtendHold request);

    record ExtendRequest(Instant until) {
    }

    record ExtendHold(String reference, Instant until) {
    }

    /** Inspected returned units; resaleable ones go back on sale. 409 RETURN_ALREADY_RECORDED for a repeat. */
    @PostExchange("/returns")
    ApiResponse<Object> recordReturn(@RequestBody ReturnRequest request);

    record ReturnRequest(String reference, UUID variantId, int quantity, boolean resaleable) {
    }

    @GetExchange("/stock")
    ApiResponse<List<Availability>> availability(@RequestParam("variantIds") Collection<UUID> variantIds);

    record ReserveRequest(String reference, Instant expiresAt, List<Line> lines) {
    }

    record Line(UUID variantId, int quantity) {
    }

    @GetExchange("/pickup-points")
    ApiResponse<List<PickupPoint>> pickupPoints(@RequestParam List<UUID> vendorIds);

    /** Where a store's parcels leave from, on the map. Stores with none are absent. */
    record PickupPoint(UUID vendorId, UUID warehouseId, java.math.BigDecimal latitude, java.math.BigDecimal longitude) {
    }

    record Availability(UUID variantId, int available) {
    }
}
