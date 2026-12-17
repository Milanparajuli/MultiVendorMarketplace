package com.multivendor.marketplace.communication.web;

import com.multivendor.marketplace.communication.notify.AlertSettings;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Which notifications the marketplace's staff receive, and low-stock notices to stores. Administrators. */
@RestController
@RequestMapping("/api/v1/admin/email/alerts")
@PreAuthorize("hasRole('ADMIN')")
public class AlertSettingsController {

    private final AlertSettings settings;

    public AlertSettingsController(AlertSettings settings) {
        this.settings = settings;
    }

    @GetMapping
    public ApiResponse<AlertSettings.Settings> get() {
        return ApiResponse.ok(settings.get(), "Notification settings.");
    }

    @PutMapping
    public ApiResponse<Void> save(@RequestBody AlertSettings.Settings body) {
        settings.save(new AlertSettings.Settings(body.notifyStores(), body.staff() == null ? List.of() : body.staff()));
        return ApiResponse.ok("Notification settings saved.");
    }
}
