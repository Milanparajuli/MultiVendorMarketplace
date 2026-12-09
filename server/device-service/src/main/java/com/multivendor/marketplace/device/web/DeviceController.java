package com.multivendor.marketplace.device.web;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.api.CursorPage;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.device.activity.DeviceService;
import com.multivendor.marketplace.device.query.DeviceQueryMapper.LoginEventFilter;
import com.multivendor.marketplace.device.query.DeviceQueryService;
import com.multivendor.marketplace.device.query.DeviceRows.LoginEventRow;
import com.multivendor.marketplace.device.web.dto.DeviceDtos.DeviceResponse;
import com.multivendor.marketplace.device.web.dto.DeviceDtos.PushTokenRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * The signed-in user's own devices and sign-in history (plan feature DEVICE_MANAGEMENT). Registering a device for
 * notifications is open on every plan: notifications are not part of device management.
 */
@Validated
@RestController
@RequestMapping("/api/v1/devices")
@RequiredArgsConstructor
public class DeviceController {

    private final DeviceQueryService queries;
    private final DeviceService devices;

    /** Devices this account has signed in from, most recently active first. Send X-Device-Id to have your current device marked. */
    @com.multivendor.marketplace.shared.kernel.tenant.RequiresFeature(com.multivendor.marketplace.shared.kernel.tenant.Feature.DEVICE_MANAGEMENT)
    @GetMapping
    public ApiResponse<List<DeviceResponse>> list(@RequestHeader(value = "X-Device-Id", required = false) String currentDeviceId) {
        UUID userId = CurrentUser.require().id();
        return ApiResponse.ok(queries.devices(userId).stream().map(d -> DeviceResponse.from(d, currentDeviceId)).toList(),
                "Devices loaded.");
    }

    /** Sign-ins, failed sign-in attempts and sign-outs on this account, newest first. Cursor-paginated. */
    @com.multivendor.marketplace.shared.kernel.tenant.RequiresFeature(com.multivendor.marketplace.shared.kernel.tenant.Feature.DEVICE_MANAGEMENT)
    @GetMapping("/login-history")
    public ApiResponse<CursorPage<LoginEventRow>> loginHistory(@RequestParam(required = false) @Size(max = 200) String cursor,
                                                               @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        var filter = new LoginEventFilter(CurrentUser.require().id(), null, null, null, null);
        return ApiResponse.ok(queries.loginEvents(filter, cursor, size), "Sign-in history loaded.");
    }

    /** End every session on one of your devices, for example a lost phone. Its notifications stop as well. */
    @com.multivendor.marketplace.shared.kernel.tenant.RequiresFeature(com.multivendor.marketplace.shared.kernel.tenant.Feature.DEVICE_MANAGEMENT)
    @PostMapping("/{id}/sign-out")
    public ApiResponse<DeviceResponse> signOut(@PathVariable UUID id) {
        return ApiResponse.ok(DeviceResponse.from(devices.signOut(id), null), "Device signed out.");
    }

    /**
     * Register the notification token (Firebase) of the device making the request, named by its X-Device-Id (the one
     * it sent when signing in). The usual call for apps and browsers; works on every plan. The device must be signed in.
     */
    @PutMapping("/current/push-token")
    public ApiResponse<DeviceResponse> registerCurrentPushToken(@RequestHeader("X-Device-Id") String deviceId,
                                                                @Valid @RequestBody PushTokenRequest body) {
        return ApiResponse.ok(DeviceResponse.from(devices.registerPushToken(devices.currentDevice(deviceId), body.token()), deviceId),
                "Notifications enabled for this device.");
    }

    /** Stop notifications to the device making the request (by its X-Device-Id), for example on sign-out. */
    @DeleteMapping("/current/push-token")
    public ApiResponse<DeviceResponse> removeCurrentPushToken(@RequestHeader("X-Device-Id") String deviceId) {
        return ApiResponse.ok(DeviceResponse.from(devices.removePushToken(devices.currentDevice(deviceId)), deviceId),
                "Notifications disabled for this device.");
    }

    /** Register a device's notification token (Firebase) by its id in the device list. The device must be signed in. */
    @PutMapping("/{id}/push-token")
    public ApiResponse<DeviceResponse> registerPushToken(@PathVariable UUID id, @Valid @RequestBody PushTokenRequest body) {
        return ApiResponse.ok(DeviceResponse.from(devices.registerPushToken(id, body.token()), null), "Notifications enabled for this device.");
    }

    /** Stop notifications to this device. */
    @DeleteMapping("/{id}/push-token")
    public ApiResponse<DeviceResponse> removePushToken(@PathVariable UUID id) {
        return ApiResponse.ok(DeviceResponse.from(devices.removePushToken(id), null), "Notifications disabled for this device.");
    }
}
