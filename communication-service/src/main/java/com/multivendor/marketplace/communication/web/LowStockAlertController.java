package com.multivendor.marketplace.communication.web;

import com.multivendor.marketplace.communication.notify.LowStockAlerts;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Low-stock alerts: whether stores are notified and administrators emailed. Administrators. */
@RestController
@RequestMapping("/api/v1/admin/email/low-stock-alerts")
@PreAuthorize("hasRole('ADMIN')")
public class LowStockAlertController {

    private final LowStockAlerts alerts;

    public LowStockAlertController(LowStockAlerts alerts) {
        this.alerts = alerts;
    }

    @GetMapping
    public ApiResponse<LowStockAlerts.Choice> get() {
        return ApiResponse.ok(alerts.get(), "Low-stock alerts.");
    }

    @PutMapping
    public ApiResponse<Void> save(@RequestBody LowStockAlerts.Choice choice) {
        alerts.save(choice);
        return ApiResponse.ok("Low-stock alerts saved.");
    }
}
