package com.multivendor.marketplace.communication.client;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

/** A store's members holding a permission. vendor-service scope {@code vendor.read}. */
@HttpExchange("/internal/v1/vendors")
public interface VendorMembersClient {

    @GetExchange("/{vendorId}/members")
    ApiResponse<List<Member>> members(@PathVariable UUID vendorId, @RequestParam String permission);

    record Member(UUID vendorId, UUID userId) {
    }
}
