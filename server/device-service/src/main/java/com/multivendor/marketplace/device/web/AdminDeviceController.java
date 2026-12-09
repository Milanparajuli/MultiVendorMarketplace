package com.multivendor.marketplace.device.web;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.api.CursorPage;
import com.multivendor.marketplace.device.query.DeviceQueryMapper.LoginEventFilter;
import com.multivendor.marketplace.device.query.DeviceQueryService;
import com.multivendor.marketplace.device.query.DeviceRows.LoginEventRow;
import com.multivendor.marketplace.device.web.dto.DeviceDtos.AdminDeviceResponse;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Security investigation: who signed in from where. ADMIN only. */
@Validated
@RestController
@RequestMapping("/api/v1/admin/devices")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminDeviceController {

    private final DeviceQueryService queries;

    /** Sign-in activity across all accounts, newest first: filter by account, type (SIGNED_IN, SIGN_IN_FAILED, SIGNED_OUT), IP address or time range. ADMIN only. */
    @GetMapping("/login-events")
    public ApiResponse<CursorPage<LoginEventRow>> loginEvents(
            @RequestParam(required = false) UUID userId,
            @RequestParam(required = false) @Pattern(regexp = "SIGNED_IN|SIGN_IN_FAILED|SIGNED_OUT") String type,
            @RequestParam(required = false) @Pattern(regexp = "^[0-9A-Fa-f:.]{2,45}$") String ip,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) @Size(max = 200) String cursor,
            @RequestParam(defaultValue = "50") @Min(1) @Max(100) int size) {
        return ApiResponse.ok(queries.loginEvents(new LoginEventFilter(userId, type, ip, from, to), cursor, size), "Sign-in activity loaded.");
    }

    /** Every device an account has signed in from. ADMIN only. */
    @GetMapping("/users/{userId}")
    public ApiResponse<List<AdminDeviceResponse>> userDevices(@PathVariable UUID userId) {
        return ApiResponse.ok(queries.devices(userId).stream().map(AdminDeviceResponse::from).toList(), "Devices loaded.");
    }
}
