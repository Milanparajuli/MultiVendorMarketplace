package com.multivendor.marketplace.inventory.web;

import com.multivendor.marketplace.inventory.warehouse.WarehouseTransferService;
import com.multivendor.marketplace.inventory.warehouse.WarehouseTransferService.Arrival;
import com.multivendor.marketplace.inventory.warehouse.WarehouseTransferService.Check;
import com.multivendor.marketplace.inventory.web.dto.InventoryDtos;
import com.multivendor.marketplace.inventory.web.dto.InventoryDtos.StockLevelsResponse;
import com.multivendor.marketplace.inventory.web.dto.InventoryDtos.TransferCheckRequest;
import com.multivendor.marketplace.inventory.web.dto.InventoryDtos.TransferDispatchRequest;
import com.multivendor.marketplace.inventory.web.dto.InventoryDtos.TransferReceiveRequest;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/**
 * Stock moves for transfer-service's transfers between a store's warehouses. Not routed by the gateway. Every
 * endpoint needs scope {@code inventory.transfer}; writes are all lines or none and idempotent on the transfer number.
 */
@Validated
@RestController
@RequestMapping("/internal/v1/transfers")
@RequiredArgsConstructor
public class InternalTransferController {

    private final WarehouseTransferService transfers;

    /** Checks that both warehouses are the store's and open and every variant is the store's; returns names, SKUs and units at the source. Scope inventory.transfer. */
    @PostMapping("/check")
    @PreAuthorize("hasAuthority('SCOPE_inventory.transfer')")
    public ApiResponse<Check> check(@Valid @RequestBody TransferCheckRequest body) {
        distinct(body.variantIds(), Function.identity(), "variantIds");
        return ApiResponse.ok(transfers.check(body.vendorId(), body.fromWarehouseId(), body.toWarehouseId(), body.variantIds()),
                "Transfer checked.");
    }

    /**
     * Takes the units out of the source warehouse: they are not sellable while in transit. All lines or none;
     * TRANSFER_STOCK_SHORT names each line that the warehouse cannot cover (units held for orders cannot be sent).
     * Idempotent on the transfer number. Scope inventory.transfer.
     */
    @PostMapping("/{reference}/dispatch")
    @PreAuthorize("hasAuthority('SCOPE_inventory.transfer')")
    public ApiResponse<List<StockLevelsResponse>> dispatch(@PathVariable @Pattern(regexp = InventoryDtos.REFERENCE) String reference,
                                                           @Valid @RequestBody TransferDispatchRequest body) {
        distinct(body.lines(), InventoryDtos.TransferLine::variantId, "lines");
        Map<UUID, Integer> lines = new LinkedHashMap<>();
        body.lines().forEach(l -> lines.put(l.variantId(), l.quantity()));
        var after = transfers.dispatch(reference, body.vendorId(), body.fromWarehouseId(), body.toWarehouseId(), lines,
                clean(body.note()), body.actorId().toString());
        return ApiResponse.ok(after.stream().map(StockLevelsResponse::from).toList(), "Transfer dispatched.");
    }

    /**
     * Books what arrived into the destination warehouse: received units go on sale there, damaged units are recorded
     * as damaged; what is missing stays out of stock. Never more than was sent. Idempotent on the transfer number.
     * Scope inventory.transfer.
     */
    @PostMapping("/{reference}/receive")
    @PreAuthorize("hasAuthority('SCOPE_inventory.transfer')")
    public ApiResponse<List<StockLevelsResponse>> receive(@PathVariable @Pattern(regexp = InventoryDtos.REFERENCE) String reference,
                                                          @Valid @RequestBody TransferReceiveRequest body) {
        distinct(body.lines(), InventoryDtos.TransferArrival::variantId, "lines");
        Map<UUID, Arrival> lines = new LinkedHashMap<>();
        body.lines().forEach(l -> lines.put(l.variantId(), new Arrival(l.received(), l.damaged())));
        var after = transfers.receive(reference, body.vendorId(), body.toWarehouseId(), lines, clean(body.note()),
                body.actorId().toString());
        return ApiResponse.ok(after.stream().map(StockLevelsResponse::from).toList(), "Transfer received.");
    }

    private static <T> void distinct(List<T> items, Function<T, UUID> id, String field) {
        java.util.Set<UUID> seen = new java.util.HashSet<>();
        for (int i = 0; i < items.size(); i++) {
            if (!seen.add(id.apply(items.get(i)))) {
                throw BusinessException.invalidField(field + "[" + i + "]", "Duplicate", "appears more than once");
            }
        }
    }

    private static String clean(String note) {
        return note == null || note.isBlank() ? null : note.strip();
    }
}
