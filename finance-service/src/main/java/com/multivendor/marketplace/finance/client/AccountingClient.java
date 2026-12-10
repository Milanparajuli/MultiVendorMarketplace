package com.multivendor.marketplace.finance.client;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** accounting-service: the marketplace's VAT registration, and what the books say each store is owed (scope accounting.read). */
@HttpExchange("/internal/v1/accounting")
public interface AccountingClient {

    @GetExchange("/tax-profile")
    ApiResponse<TaxProfile> taxProfile();

    @GetExchange("/store-balances")
    ApiResponse<List<StoreBalance>> storeBalances();

    record TaxProfile(boolean vatRegistered, int vatRateBps) {
    }

    record StoreBalance(UUID partyId, String partyName, BigDecimal balance) {
    }
}
