package com.multivendor.marketplace.tenant.web;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.tenant.TenantContext;
import com.multivendor.marketplace.tenant.tenant.TenantDirectory;
import com.multivendor.marketplace.tenant.web.dto.TenantDtos.CurrentTenantResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** The marketplace being visited, for its storefront and dashboards. */
@RestController
@RequiredArgsConstructor
public class CurrentTenantController {

    private final TenantDirectory directory;

    /**
     * Name, status and the features and limits of this marketplace's plan, so that the frontend shows only
     * what is available. Public. The marketplace comes from the host name or the {@code X-Tenant} header.
     */
    @GetMapping("/api/v1/tenant")
    @SecurityRequirements
    public ApiResponse<CurrentTenantResponse> current() {
        return ApiResponse.ok(CurrentTenantResponse.from(directory.entitlements(TenantContext.requireTenantId())), "Marketplace loaded.");
    }
}
