package com.multivendor.marketplace.finance.client;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

import java.time.Instant;
import java.util.UUID;

/** vendor-service: a store's tax identity and payout account (scope vendor.payouts). */
@HttpExchange("/internal/v1/vendors")
public interface VendorPayoutClient {

    @GetExchange("/{vendorId}/payout-profile")
    ApiResponse<PayoutProfile> profile(@PathVariable UUID vendorId);

    record PayoutProfile(UUID vendorId, String businessName, String businessAddress, String pan, String status, Account account,
                         boolean changePending, Instant accountVerifiedAt) {
    }

    record Account(String method, String accountName, String maskedNumber, String bankName, String bankBranch) {
    }
}
