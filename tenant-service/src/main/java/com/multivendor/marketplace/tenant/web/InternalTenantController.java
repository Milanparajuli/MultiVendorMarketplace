package com.multivendor.marketplace.tenant.web;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.error.CommonErrorCode;
import com.multivendor.marketplace.shared.kernel.tenant.Entitlements;
import com.multivendor.marketplace.shared.kernel.tenant.TenantDirectoryClient.ResolvedTenant;
import com.multivendor.marketplace.tenant.tenant.TenantAdminService;
import com.multivendor.marketplace.tenant.tenant.TenantDirectory;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** For the gateway and the other services. Not routed by the gateway. */
@Validated
@RestController
@RequestMapping("/internal/v1/tenants")
@RequiredArgsConstructor
public class InternalTenantController {

    private final TenantDirectory directory;
    private final TenantAdminService tenants;
    private final com.multivendor.marketplace.tenant.tenant.TenantRepository tenantsRepo;
    private final com.multivendor.marketplace.tenant.database.MarketplaceDatabaseService databases;
    private final com.multivendor.marketplace.tenant.config.TenancyAdminProperties properties;

    /** One marketplace in {@link #list}. */
    public record MarketplaceEntry(UUID tenantId, String slug, com.multivendor.marketplace.shared.kernel.tenant.TenantStatus status) {
    }

    /**
     * Every marketplace with its status, for platform services that work across all of them (scheduler-service).
     * Scope tenant.read.
     */
    @GetMapping
    @PreAuthorize("hasAuthority('SCOPE_tenant.read')")
    public ApiResponse<java.util.List<MarketplaceEntry>> list() {
        return ApiResponse.ok(tenantsRepo.findAll(org.springframework.data.domain.Sort.by("createdAt")).stream()
                .map(t -> new MarketplaceEntry(t.getId(), t.getSlug(), t.getStatus())).toList(), "Marketplaces loaded.");
    }

    /** What the marketplace may do now. Scope tenant.read. Cached by the caller until a change event. */
    @GetMapping("/{tenantId}/entitlements")
    @PreAuthorize("hasAuthority('SCOPE_tenant.read')")
    public ApiResponse<Entitlements> entitlements(@PathVariable UUID tenantId) {
        return ApiResponse.ok(directory.entitlements(tenantId), "Entitlements loaded.");
    }

    /** The marketplace behind a slug or a verified custom domain. Scope tenant.read. */
    @GetMapping("/resolve")
    @PreAuthorize("hasAuthority('SCOPE_tenant.read')")
    public ApiResponse<ResolvedTenant> resolve(@RequestParam(required = false) @Size(max = 40) @Pattern(regexp = "^[a-z0-9-]+$") String slug,
                                               @RequestParam(required = false) @Size(max = 253) @Pattern(regexp = "^[a-z0-9.-]+$") String host) {
        return ApiResponse.ok(directory.resolve(slug, host), "Marketplace resolved.");
    }

    /** The calling service has prepared its data for the marketplace. A service can only report for itself. Scope tenant.provisioning. */
    /**
     * Where the marketplace's database is and its login, for a service that holds marketplace data. The password is
     * sealed to the public key in the request (ML-KEM-1024), so only the caller can read it.
     */
    @PostMapping("/{tenantId}/database")
    @PreAuthorize("hasAuthority('SCOPE_tenant.provisioning')")
    public ApiResponse<com.multivendor.marketplace.shared.kernel.tenant.TenantDirectoryClient.DatabaseRoute> database(
            @PathVariable UUID tenantId,
            @org.springframework.web.bind.annotation.RequestBody com.multivendor.marketplace.shared.kernel.tenant.TenantDirectoryClient.DatabaseRouteRequest body,
            Authentication caller) {
        if (!properties.services().contains(caller.getName()) || body == null || body.publicKey() == null) {
            throw new BusinessException(CommonErrorCode.FORBIDDEN);
        }
        return ApiResponse.ok(databases.routeFor(tenantId, body.publicKey()), "Database route loaded.");
    }

    @PostMapping("/{tenantId}/services/{service}/ready")
    @PreAuthorize("hasAuthority('SCOPE_tenant.provisioning')")
    public ApiResponse<Void> ready(@PathVariable UUID tenantId, @PathVariable String service, Authentication caller) {
        if (!service.equals(caller.getName())) {
            throw new BusinessException(CommonErrorCode.FORBIDDEN);
        }
        tenants.serviceReady(tenantId, service);
        return ApiResponse.ok("Readiness recorded.");
    }
}
