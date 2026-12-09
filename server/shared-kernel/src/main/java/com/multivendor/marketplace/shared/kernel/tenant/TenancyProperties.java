package com.multivendor.marketplace.shared.kernel.tenant;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * {@code mvm.tenancy.*}.
 *
 * @param enabled        resolve and check the tenant of every request
 * @param tenantUrl      tenant-service base URL (entitlements, provisioning)
 * @param allowPlatform  this service also serves the platform level (auth-service, tenant-service)
 * @param requireTenant  {@code /api/**} requests without a tenant are refused (false only for tenant-service)
 * @param maxAge         longest an entitlements snapshot is trusted without a change event
 */
@ConfigurationProperties("mvm.tenancy")
public record TenancyProperties(boolean enabled, String tenantUrl, boolean allowPlatform, Boolean requireTenant, Duration maxAge) {

    public TenancyProperties {
        requireTenant = requireTenant == null || requireTenant;
        maxAge = maxAge == null ? Duration.ofMinutes(10) : maxAge;
    }
}
