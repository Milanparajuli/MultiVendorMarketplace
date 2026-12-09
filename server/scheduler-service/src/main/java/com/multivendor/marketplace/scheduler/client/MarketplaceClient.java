package com.multivendor.marketplace.scheduler.client;

import com.multivendor.marketplace.common.api.ApiResponse;
import com.multivendor.marketplace.common.tenant.TenantStatus;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

import java.util.List;
import java.util.UUID;

/** tenant-service's list of marketplaces. Scope tenant.read. */
@HttpExchange("/internal/v1/tenants")
public interface MarketplaceClient {

    @GetExchange
    ApiResponse<List<Marketplace>> list();

    record Marketplace(UUID tenantId, String slug, TenantStatus status) {
    }
}
