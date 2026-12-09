package com.multivendor.marketplace.shared.persistence.tenant;

import tools.jackson.databind.JsonNode;

import java.util.UUID;

/**
 * Seeds a new marketplace's data once its schema exists (e.g. auth-service creates the first administrator).
 * Runs with the tenant current, inside the transaction that records the {@code tenant.created} event, before the
 * service reports ready; it must be safe to run twice.
 */
public interface TenantInitializer {

    void initialize(UUID tenantId, JsonNode createdPayload);
}
