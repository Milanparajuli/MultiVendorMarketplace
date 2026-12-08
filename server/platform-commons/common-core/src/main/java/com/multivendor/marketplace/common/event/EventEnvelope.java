package com.multivendor.marketplace.common.event;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

/**
 * An integration event as delivered between services.
 *
 * @param id          unique per event; receivers use it to ignore redeliveries
 * @param type        e.g. {@code vendor.status-changed}
 * @param aggregateId the id of the thing that changed
 * @param source      the publishing service
 * @param occurredAt  when it happened; delivery order is not guaranteed, so receivers compare this to skip stale events
 * @param payload     event-specific data
 */
public record EventEnvelope(
        @NotNull UUID id,
        @NotBlank @Size(max = 100) @Pattern(regexp = "^[a-z][a-z0-9.-]{2,99}$") String type,
        @NotBlank @Size(max = 100) String aggregateId,
        @NotBlank @Size(max = 60) String source,
        @NotNull Instant occurredAt,
        @NotNull JsonNode payload) {
}
