package com.multivendor.marketplace.tenant.config;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.tenant.Entitlements;
import com.multivendor.marketplace.shared.kernel.tenant.TenantDirectoryClient;
import com.multivendor.marketplace.tenant.tenant.TenantAdminService;
import com.multivendor.marketplace.tenant.tenant.TenantDirectory;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** tenant-service answers its own tenancy checks directly instead of calling itself over HTTP. */
@Component
public class LocalTenantDirectory implements TenantDirectoryClient {

    private final TenantDirectory directory;
    private final TenantAdminService tenants;

    public LocalTenantDirectory(@Lazy TenantDirectory directory, @Lazy TenantAdminService tenants) {
        this.directory = directory;
        this.tenants = tenants;
    }

    @Override
    public ApiResponse<Entitlements> entitlements(UUID tenantId) {
        return ApiResponse.ok(directory.entitlements(tenantId), "Entitlements loaded.");
    }

    @Override
    public ApiResponse<ResolvedTenant> resolve(String slug, String host) {
        return ApiResponse.ok(directory.resolve(slug, host), "Marketplace resolved.");
    }

    /** tenant-service holds no marketplace data, so it never opens a marketplace database. */
    @Override
    public ApiResponse<DatabaseRoute> database(UUID tenantId, DatabaseRouteRequest body) {
        throw new UnsupportedOperationException("tenant-service holds no marketplace data");
    }

    /** tenant-service has no schema per marketplace, so nothing here asks for the list (see InternalTenantController). */
    @Override
    public ApiResponse<java.util.List<MarketplaceEntry>> list() {
        throw new UnsupportedOperationException("tenant-service reads its own tenants");
    }

    @Override
    public ApiResponse<Void> ready(UUID tenantId, String service) {
        tenants.serviceReady(tenantId, service);
        return ApiResponse.ok("Readiness recorded.");
    }
}
