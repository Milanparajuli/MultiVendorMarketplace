package com.multivendor.marketplace.shared.kernel.tenant;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

import java.util.UUID;

/** tenant-service's internal API (scope tenant.read; tenant.provisioning for {@link #ready}). */
@HttpExchange("/internal/v1/tenants")
public interface TenantDirectoryClient {

    @GetExchange("/{tenantId}/entitlements")
    ApiResponse<Entitlements> entitlements(@PathVariable UUID tenantId);

    /** By slug (e.g. {@code himalbazaar}) or by host name (custom domain); exactly one is given. */
    @GetExchange("/resolve")
    ApiResponse<ResolvedTenant> resolve(@RequestParam(value = "slug", required = false) String slug,
                                        @RequestParam(value = "host", required = false) String host);

    /** Every marketplace and its status (scope tenant.read). */
    @GetExchange
    ApiResponse<java.util.List<MarketplaceEntry>> list();

    record MarketplaceEntry(UUID tenantId, String slug, TenantStatus status) {
    }

    /** A service reports that its data for the tenant is ready. */
    @PostExchange("/{tenantId}/services/{service}/ready")
    ApiResponse<Void> ready(@PathVariable UUID tenantId, @PathVariable String service);

    record ResolvedTenant(UUID tenantId, String slug, String name, TenantStatus status) {
    }
}
