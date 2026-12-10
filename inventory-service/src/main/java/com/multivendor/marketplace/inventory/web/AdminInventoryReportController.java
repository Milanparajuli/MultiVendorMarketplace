package com.multivendor.marketplace.inventory.web;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** What is running out across all stores (guide 15.6 "What's running out?"). MODERATOR, FINANCE or ADMIN. */
@Validated
@RestController
@RequestMapping("/api/v1/admin/inventory")
@PreAuthorize("hasAnyRole('MODERATOR', 'FINANCE', 'ADMIN')")
public class AdminInventoryReportController {

    private final JdbcClient jdbc;

    public AdminInventoryReportController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record StockSummary(long variants, long outOfStock, long lowStock, long damagedUnits) {
    }

    /** available = physical - reserved; low when at or below the store's threshold, out when nothing is available. */
    public record LowStockRow(UUID variantId, UUID productId, UUID vendorId, String sku, int physical, int reserved, int damaged,
                              int available, int lowStockThreshold) {
    }

    public record LowStockPage(StockSummary summary, List<LowStockRow> content, int page, boolean more) {
    }

    /** Variants at or below their low-stock threshold, emptiest first, with totals for the dashboard. */
    @GetMapping("/low-stock")
    @Transactional(readOnly = true)
    public ApiResponse<LowStockPage> lowStock(@RequestParam(defaultValue = "0") @Min(0) @Max(10_000) int page,
                                              @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size) {
        StockSummary summary = jdbc.sql("""
                select count(*) as variants, count(*) filter (where physical - reserved <= 0) as out_of_stock,
                       count(*) filter (where physical - reserved > 0 and physical - reserved <= low_stock_threshold) as low_stock,
                       coalesce(sum(damaged), 0) as damaged_units
                from stock_items""").query(StockSummary.class).single();
        List<LowStockRow> rows = jdbc.sql("""
                        select variant_id, product_id, vendor_id, sku, physical, reserved, damaged, physical - reserved as available,
                               low_stock_threshold
                        from stock_items where physical - reserved <= low_stock_threshold
                        order by physical - reserved, sku limit :limit offset :offset""")
                .param("limit", size + 1).param("offset", page * size).query(LowStockRow.class).list();
        boolean more = rows.size() > size;
        return ApiResponse.ok(new LowStockPage(summary, more ? rows.subList(0, size) : rows, page, more), "Low stock listed.");
    }
}
