package com.multivendor.marketplace.inventory.web;

import com.multivendor.marketplace.inventory.warehouse.WarehouseService;
import com.multivendor.marketplace.inventory.warehouse.WarehouseService.Warehouse;
import com.multivendor.marketplace.inventory.web.dto.InventoryDtos.WarehouseRequest;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** A store's warehouses, shops or pickup points (up to 20). Every store has a main one. Needs MANAGE_INVENTORY. */
@RestController
@RequestMapping("/api/v1/inventory/vendors/{vendorId}/warehouses")
@RequiredArgsConstructor
public class WarehouseController {

    private final WarehouseService warehouses;

    /** Main first, then open ones by name, closed ones last; with units, damaged units and variants held. */
    @GetMapping
    public ApiResponse<List<Warehouse>> list(@PathVariable UUID vendorId) {
        return ApiResponse.ok(warehouses.list(vendorId), "Warehouses loaded.");
    }

    @PostMapping
    public ResponseEntity<ApiResponse<Warehouse>> create(@PathVariable UUID vendorId, @Valid @RequestBody WarehouseRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(warehouses.create(vendorId, body), "Warehouse added."));
    }

    @PutMapping("/{warehouseId}")
    public ApiResponse<Warehouse> update(@PathVariable UUID vendorId, @PathVariable UUID warehouseId, @Valid @RequestBody WarehouseRequest body) {
        return ApiResponse.ok(warehouses.update(vendorId, warehouseId, body), "Warehouse updated.");
    }

    /** Restocks without a warehouse go to the main one, and dispatches take units from it first. */
    @PostMapping("/{warehouseId}/main")
    public ApiResponse<Warehouse> makeMain(@PathVariable UUID vendorId, @PathVariable UUID warehouseId) {
        return ApiResponse.ok(warehouses.makeMain(vendorId, warehouseId), "Main warehouse changed.");
    }

    /** Close a warehouse; only an empty one that is not the main one. */
    @DeleteMapping("/{warehouseId}/active")
    public ApiResponse<Warehouse> close(@PathVariable UUID vendorId, @PathVariable UUID warehouseId) {
        return ApiResponse.ok(warehouses.setActive(vendorId, warehouseId, false), "Warehouse closed.");
    }

    @PutMapping("/{warehouseId}/active")
    public ApiResponse<Warehouse> open(@PathVariable UUID vendorId, @PathVariable UUID warehouseId) {
        return ApiResponse.ok(warehouses.setActive(vendorId, warehouseId, true), "Warehouse opened.");
    }
}
