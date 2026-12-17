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

    /**
     * Where the marketplace's database is and how to sign in to it (scope tenant.provisioning). The password comes
     * sealed to {@code publicKey} ({@link com.multivendor.marketplace.shared.kernel.security.PqcBox}, ML-KEM-1024), with
     * context {@code db-password:<tenant id>}: only the caller can read it. Fails with TENANT_NOT_READY (409) until the
     * database exists.
     */
    @PostExchange("/{tenantId}/database")
    ApiResponse<DatabaseRoute> database(@PathVariable UUID tenantId, @org.springframework.web.bind.annotation.RequestBody DatabaseRouteRequest body);

    /** @param publicKey the caller's ML-KEM-1024 public key, X.509 encoded, base64 */
    record DatabaseRouteRequest(String publicKey) {
    }

    /** @param version goes up by one each time the password is changed */
    /**
     * {@code jdbcUrl} is for requests (through the connection pooler when there is one); {@code directJdbcUrl} goes
     * straight to PostgreSQL, for migrations. Null {@code directJdbcUrl}: the same as {@code jdbcUrl}.
     */
    record DatabaseRoute(String jdbcUrl, String database, String username, String sealedPassword, int version, String directJdbcUrl) {

        public DatabaseRoute(String jdbcUrl, String database, String username, String sealedPassword, int version) {
            this(jdbcUrl, database, username, sealedPassword, version, null);
        }

        @Override
        public String toString() {
            return "DatabaseRoute[jdbcUrl=" + jdbcUrl + ", directJdbcUrl=" + directJdbcUrl + ", database=" + database
                    + ", username=" + username + ", version=" + version + "]";
        }
    }
}
