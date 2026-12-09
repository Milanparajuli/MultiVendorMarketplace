package com.multivendor.marketplace.shared.kernel.vendor;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

import java.util.List;
import java.util.UUID;

/** vendor-service's internal API (scope {@code vendor.read}), as an HTTP interface client. */
@HttpExchange("/internal/v1/vendors")
public interface VendorDirectoryClient {

    @GetExchange("/{vendorId}")
    ApiResponse<VendorInfo> vendor(@PathVariable UUID vendorId);

    @GetExchange("/{vendorId}/members/{userId}")
    ApiResponse<Membership> membership(@PathVariable UUID vendorId, @PathVariable UUID userId);

    record Membership(UUID vendorId, UUID userId, String role, List<String> permissions) {
        public Membership {
            permissions = permissions == null ? List.of() : List.copyOf(permissions);
        }
    }

    record VendorInfo(UUID id, String slug, String displayName, String status, boolean sellable) {
    }
}
