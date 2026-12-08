package com.multivendor.marketplace.auth.web;

import jakarta.servlet.http.HttpServletRequest;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Where a request came from, recorded with sessions and sign-in history for the user's and investigators' benefit.
 * The address is the client's as resolved from trusted proxy headers ({@code server.forward-headers-strategy}).
 *
 * <p>Device headers are optional and informational: values that do not match their format are dropped, never
 * rejected, so a broken client can still sign in.
 * <ul>
 *   <li>{@code X-Device-Id}: a random id the app generates once and keeps (8-64 of A-Z a-z 0-9 . _ : -)</li>
 *   <li>{@code X-Device-Name}: e.g. "Sita's Pixel 8" (up to 80 characters)</li>
 *   <li>{@code X-Client-Platform}: web, android or ios</li>
 *   <li>{@code X-App-Version}: e.g. 1.4.2</li>
 * </ul>
 */
public record ClientInfo(String ipAddress, String userAgent, String deviceId, String deviceName, String platform,
                         String appVersion) {

    public static final String DEVICE_ID_HEADER = "X-Device-Id";

    private static final int MAX_IP = 45;
    private static final int MAX_AGENT = 255;
    private static final Pattern DEVICE_ID = Pattern.compile("^[A-Za-z0-9._:-]{8,64}$");
    private static final Pattern DEVICE_NAME = Pattern.compile("^[^<>\\p{Cntrl}]{1,80}$");
    private static final Pattern APP_VERSION = Pattern.compile("^[0-9A-Za-z.+-]{1,32}$");
    private static final Set<String> PLATFORMS = Set.of("web", "android", "ios");

    public static ClientInfo from(HttpServletRequest request) {
        String platform = request.getHeader("X-Client-Platform");
        platform = platform == null ? null : platform.strip().toLowerCase(Locale.ROOT);
        return new ClientInfo(truncate(request.getRemoteAddr(), MAX_IP), sanitize(request.getHeader("User-Agent")),
                matching(request.getHeader(DEVICE_ID_HEADER), DEVICE_ID),
                matching(request.getHeader("X-Device-Name"), DEVICE_NAME),
                platform != null && PLATFORMS.contains(platform) ? platform : null,
                matching(request.getHeader("X-App-Version"), APP_VERSION));
    }

    private static String matching(String value, Pattern pattern) {
        if (value == null) {
            return null;
        }
        String stripped = value.strip();
        return pattern.matcher(stripped).matches() ? stripped : null;
    }

    private static String sanitize(String value) {
        if (value == null) {
            return null;
        }
        return truncate(value.replaceAll("\\p{Cntrl}", ""), MAX_AGENT);
    }

    private static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
