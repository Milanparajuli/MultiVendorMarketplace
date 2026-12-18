package com.multivendor.marketplace.tenant.web;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.tenant.TenantContext;
import com.multivendor.marketplace.shared.kernel.tenant.TenantDirectoryClient.ResolvedTenant;
import com.multivendor.marketplace.tenant.tenant.TenantDirectory;
import com.multivendor.marketplace.tenant.web.dto.TenantDtos.CurrentTenantResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** The marketplace being visited, for its storefront and dashboards. */
@Validated
@RestController
@RequiredArgsConstructor
public class CurrentTenantController {

    private final TenantDirectory directory;

    /**
     * Name, status and the features and limits of this marketplace's plan, so that the frontend shows only
     * what is available. Public. The marketplace comes from the host name or the {@code X-Tenant} header (its id).
     */
    @GetMapping("/api/v1/tenant")
    @SecurityRequirements
    public ApiResponse<CurrentTenantResponse> current() {
        return ApiResponse.ok(CurrentTenantResponse.from(directory.entitlements(TenantContext.requireTenantId())), "Marketplace loaded.");
    }

    /**
     * The id of the marketplace with this slug. A web address carries the slug; every other call names the
     * marketplace by id in {@code X-Tenant}. Public.
     */
    @GetMapping("/api/v1/tenant/by-slug/{slug}")
    @SecurityRequirements
    public ApiResponse<TenantReference> bySlug(@PathVariable @Size(max = 40) @Pattern(regexp = "^[a-z0-9-]+$") String slug) {
        ResolvedTenant found = directory.resolve(slug, null);
        return ApiResponse.ok(new TenantReference(found.tenantId(), found.slug(), found.name()), "Marketplace found.");
    }

    public record TenantReference(UUID id, String slug, String name) {
    }
}
