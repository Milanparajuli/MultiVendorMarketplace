package com.multivendor.marketplace.device.query;

import java.time.Instant;
import java.util.UUID;

public final class DeviceRows {

    private DeviceRows() {
    }

    /** {@code signedIn}: the device's newest sign-in is later than its newest sign-out. */
    public record DeviceRow(UUID id, UUID userId, String deviceId, String name, String platform, String appVersion,
                            String userAgent, String lastIp, Instant firstSeenAt, Instant lastSeenAt, Instant lastSignInAt,
                            Instant signedOutAt, boolean signedIn, boolean pushEnabled) {
    }

    public record LoginEventRow(UUID id, UUID userId, String eventType, String method, String reason, String deviceId,
                                String deviceName, String platform, String appVersion, String ipAddress, String userAgent,
                                Instant occurredAt) {
    }
}
