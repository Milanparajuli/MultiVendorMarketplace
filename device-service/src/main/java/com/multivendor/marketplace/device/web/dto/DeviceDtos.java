package com.multivendor.marketplace.device.web.dto;

import com.multivendor.marketplace.device.query.DeviceRows.DeviceRow;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

import java.time.Instant;
import java.util.UUID;

public final class DeviceDtos {

    private DeviceDtos() {
    }

    /** @param token the FCM or APNs registration token of this app install */
    public record PushTokenRequest(@NotBlank @Pattern(regexp = "^[A-Za-z0-9:_.\\-]{20,512}$") String token) {
    }

    /**
     * A device in the user's list. {@code current}: the device this request came from (its X-Device-Id).
     * {@code signedIn}: it has signed in since it was last signed out.
     */
    public record DeviceResponse(UUID id, String name, String platform, String appVersion, String lastIp, Instant firstSeenAt,
                                 Instant lastSeenAt, Instant lastSignInAt, boolean signedIn, boolean pushEnabled, boolean current) {

        public static DeviceResponse from(DeviceRow d, String currentDeviceId) {
            return new DeviceResponse(d.id(), d.name(), d.platform(), d.appVersion(), d.lastIp(), d.firstSeenAt(), d.lastSeenAt(),
                    d.lastSignInAt(), d.signedIn(), d.pushEnabled(), d.deviceId().equals(currentDeviceId));
        }
    }

    /** A device as administrators see it, including the app's device id and user agent. */
    public record AdminDeviceResponse(UUID id, UUID userId, String deviceId, String name, String platform, String appVersion,
                                      String userAgent, String lastIp, Instant firstSeenAt, Instant lastSeenAt,
                                      Instant lastSignInAt, Instant signedOutAt, boolean signedIn, boolean pushEnabled) {

        public static AdminDeviceResponse from(DeviceRow d) {
            return new AdminDeviceResponse(d.id(), d.userId(), d.deviceId(), d.name(), d.platform(), d.appVersion(), d.userAgent(),
                    d.lastIp(), d.firstSeenAt(), d.lastSeenAt(), d.lastSignInAt(), d.signedOutAt(), d.signedIn(), d.pushEnabled());
        }
    }
}
