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
 * @param tenantUrl         tenant-service, which knows each marketplace's slug and domains
 * @param tenantCacheTtl    how long a marketplace lookup is reused (unknown names: a quarter of it)
 * @param maxRequestsPerMarketplace requests of one marketplace in flight at once per gateway instance; more get 429
 */
@Validated
@ConfigurationProperties("mvm.gateway")
public record GatewayProperties(List<String> allowedOrigins, @Min(1) int authRateLimit, @NotNull Duration authRateWindow,
                                @jakarta.validation.constraints.NotBlank String tenantUrl, @NotNull Duration tenantCacheTtl,
                                @Min(1) int maxRequestsPerMarketplace) {

    public GatewayProperties {
        allowedOrigins = allowedOrigins == null ? List.of() : List.copyOf(allowedOrigins);
    }
}
