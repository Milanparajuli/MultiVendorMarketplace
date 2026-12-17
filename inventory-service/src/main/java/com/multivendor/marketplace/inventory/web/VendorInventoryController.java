package com.multivendor.marketplace.inventory.web;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.api.CursorPage;
import com.multivendor.marketplace.shared.kernel.api.PageResponse;
import com.multivendor.marketplace.shared.persistence.Pages;
import com.multivendor.marketplace.shared.persistence.QueryPage;
import com.multivendor.marketplace.shared.persistence.SqlLike;
import com.multivendor.marketplace.shared.kernel.vendor.VendorAccess;
import com.multivendor.marketplace.inventory.query.InventoryQueryService;
import com.multivendor.marketplace.inventory.query.InventoryRows.MovementRow;
import com.multivendor.marketplace.inventory.query.InventoryRows.StockItemRow;
import com.multivendor.marketplace.inventory.stock.StockService;
import com.multivendor.marketplace.inventory.web.dto.InventoryDtos.MovementRequest;
import com.multivendor.marketplace.inventory.web.dto.InventoryDtos.StockLevelsResponse;
import com.multivendor.marketplace.inventory.web.dto.InventoryDtos.ThresholdRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;
import java.util.UUID;

/** A vendor team's stock (guide chapter 5). Every call checks MANAGE_INVENTORY with vendor-service. */
@Validated
@RestController
@RequestMapping("/api/v1/inventory/vendors/{vendorId}/items")
@RequiredArgsConstructor
public class VendorInventoryController {

    private static final Set<String> SORTABLE = Set.of("sku", "available", "updatedAt");

    private final StockService stock;
    private final InventoryQueryService queries;
    private final VendorAccess access;
    private final com.multivendor.marketplace.inventory.warehouse.WarehouseService warehouses;

    /** The vendor's stock: physical, reserved, available and damaged per variant. Filter by SKU, low stock or damaged goods. Paged. Needs MANAGE_INVENTORY. */
    @GetMapping
    public ApiResponse<PageResponse<StockItemRow>> list(@PathVariable UUID vendorId,
                                                        @RequestParam(required = false) @Size(max = 64) String q,
                                                        @RequestParam(defaultValue = "false") boolean lowStock,
                                                        @RequestParam(defaultValue = "false") boolean damaged,
                                                        @RequestParam(defaultValue = "0") int page,
                                                        @RequestParam(defaultValue = "20") int size,
                                                        @RequestParam(required = false) String sort) {
        access.require(vendorId, StockService.VIEW);
        var pageable = Pages.request(page, size, sort, SORTABLE, Sort.by(Sort.Direction.ASC, "sku"));
        return ApiResponse.ok(queries.items(vendorId, SqlLike.contains(q), lowStock, damaged, QueryPage.of(pageable)), "Stock loaded.");
    }

    /** Stock numbers for one variant. Needs MANAGE_INVENTORY. */
    @GetMapping("/{variantId}")
    public ApiResponse<StockItemRow> get(@PathVariable UUID vendorId, @PathVariable UUID variantId) {
        access.require(vendorId, StockService.VIEW);
        return ApiResponse.ok(queries.item(vendorId, variantId), "Stock item loaded.");
    }

    /** RESTOCK and DAMAGE take a unit count, ADJUSTMENT a signed change, COUNT the counted total. */
    @PostMapping("/{variantId}/movements")
    public ApiResponse<StockLevelsResponse> move(@PathVariable UUID vendorId, @PathVariable UUID variantId,
                                                 @Valid @RequestBody MovementRequest body) {
        var levels = stock.move(vendorId, variantId, body.type(), body.quantity(), body.reason(), body.warehouseId());
        return ApiResponse.ok(StockLevelsResponse.from(levels), "Stock updated.");
    }

    /** Move units between two of the store's warehouses; what can be sold does not change. Needs MANAGE_INVENTORY. */
    @PostMapping("/{variantId}/transfers")
    public ApiResponse<StockLevelsResponse> transfer(@PathVariable UUID vendorId, @PathVariable UUID variantId,
                                                     @Valid @RequestBody com.multivendor.marketplace.inventory.web.dto.InventoryDtos.TransferRequest body) {
        var levels = stock.transfer(vendorId, variantId, body.fromWarehouseId(), body.toWarehouseId(), body.quantity(), body.reason());
        return ApiResponse.ok(StockLevelsResponse.from(levels), "Stock moved.");
    }

    /** Where a variant's units are: per warehouse, units and damaged units. Needs MANAGE_INVENTORY. */
    @GetMapping("/{variantId}/warehouses")
    public ApiResponse<java.util.List<com.multivendor.marketplace.inventory.warehouse.WarehouseService.Holding>> holdings(
            @PathVariable UUID vendorId, @PathVariable UUID variantId) {
        access.require(vendorId, StockService.VIEW);
        queries.item(vendorId, variantId);
        return ApiResponse.ok(warehouses.holdings(variantId), "Stock by warehouse loaded.");
    }

    /** Stock history for one variant, newest first, with cause, reference and who made the change. Cursor-paginated. Needs MANAGE_INVENTORY. */
    @GetMapping("/{variantId}/movements")
    public ApiResponse<CursorPage<MovementRow>> movements(@PathVariable UUID vendorId, @PathVariable UUID variantId,
                                                          @RequestParam(required = false) @Size(max = 200) String cursor,
                                                          @RequestParam(defaultValue = "50") @Min(1) @Max(100) int size) {
        access.require(vendorId, StockService.VIEW);
        return ApiResponse.ok(queries.movements(vendorId, variantId, cursor, size), "Stock history loaded.");
    }

    /** Set the available level at or below which the variant counts as low stock. Needs MANAGE_INVENTORY. */
    @PutMapping("/{variantId}/threshold")
    public ApiResponse<StockLevelsResponse> threshold(@PathVariable UUID vendorId, @PathVariable UUID variantId,
                                                      @Valid @RequestBody ThresholdRequest body) {
        return ApiResponse.ok(StockLevelsResponse.from(stock.setThreshold(vendorId, variantId, body.threshold())),
                "Low-stock alert level updated.");
    }
}
