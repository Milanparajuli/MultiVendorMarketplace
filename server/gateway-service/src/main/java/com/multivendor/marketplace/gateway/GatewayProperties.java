package com.multivendor.marketplace.gateway;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.List;

/**
 * @param allowedOrigins    browser origins allowed to call the API directly (CORS); the Next.js server needs none
 * @param authRateLimit     sign-in, registration and refresh requests allowed per client IP per window
 * @param authRateWindow    length of the rate-limit window
 */
@Validated
@ConfigurationProperties("mvm.gateway")
public record GatewayProperties(List<String> allowedOrigins, @Min(1) int authRateLimit, @NotNull Duration authRateWindow) {

    public GatewayProperties {
        allowedOrigins = allowedOrigins == null ? List.of() : List.copyOf(allowedOrigins);
    }
}
