package com.multivendor.marketplace.order.web;

import com.multivendor.marketplace.order.OrderErrorCode;
import com.multivendor.marketplace.order.report.OrderReports;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import jakarta.validation.constraints.Pattern;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The back office's dashboard numbers and order reports (guide 15.5, 15.6). MODERATOR, FINANCE or ADMIN. */
@Validated
@RestController
@RequestMapping("/api/v1/admin/orders/reports")
@PreAuthorize("hasAnyRole('MODERATOR', 'FINANCE', 'ADMIN')")
public class AdminOrderReportController {

    private static final Duration MAX_RANGE = Duration.ofDays(400);

    private final OrderReports reports;

    public AdminOrderReportController(OrderReports reports) {
        this.reports = reports;
    }

    /** What needs someone now, and today's and this month's sales (goods after discounts; Nepal days). */
    @GetMapping("/overview")
    @Transactional(readOnly = true)
    public ApiResponse<OrderReports.Overview> overview() {
        return ApiResponse.ok(reports.overview(), "Overview loaded.");
    }

    /** Sales in [from, to) by STORE, CATEGORY, PRODUCT or DAY, largest first (DAY: by date). At most 400 days, 200 rows. */
    @GetMapping("/sales")
    @Transactional(readOnly = true)
    public ApiResponse<List<OrderReports.SalesRow>> sales(@RequestParam Instant from, @RequestParam Instant to,
                                                          @RequestParam(defaultValue = "STORE") @Pattern(regexp = "^(STORE|CATEGORY|PRODUCT|DAY)$") String by) {
        range(from, to);
        return ApiResponse.ok(reports.sales(from, to, by), "Sales loaded.");
    }

    /** Open store orders by status and how long since they last moved. */
    @GetMapping("/ageing")
    @Transactional(readOnly = true)
    public ApiResponse<List<OrderReports.AgeingRow>> ageing() {
        return ApiResponse.ok(reports.ageing(), "Order ageing loaded.");
    }

    /** Each store's orders, cancellations, failed deliveries, returns and speed of acceptance in [from, to). */
    @GetMapping("/stores")
    @Transactional(readOnly = true)
    public ApiResponse<List<OrderReports.StoreRow>> stores(@RequestParam Instant from, @RequestParam Instant to) {
        range(from, to);
        return ApiResponse.ok(reports.storePerformance(from, to), "Store performance loaded.");
    }

    /** Things to look into (guide 15.3): stores buying from themselves, repeat returners, customers refusing cash on delivery. */
    @GetMapping("/risks")
    @Transactional(readOnly = true)
    public ApiResponse<List<OrderReports.RiskRow>> risks(@RequestParam Instant from, @RequestParam Instant to) {
        range(from, to);
        return ApiResponse.ok(reports.risks(from, to), "Risks loaded.");
    }

    private static void range(Instant from, Instant to) {
        if (!to.isAfter(from) || Duration.between(from, to).compareTo(MAX_RANGE) > 0) {
            throw new BusinessException(OrderErrorCode.INVALID_DATE_RANGE);
        }
    }
}
