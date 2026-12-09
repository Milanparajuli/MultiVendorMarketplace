package com.multivendor.marketplace.shared.persistence.event;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Event publishing for a service.
 *
 * @param source       this service's name, stamped on every event
 * @param subscribers  event type -> subscriber names that receive it
 * @param endpoints    subscriber name -> base URL (internal network); events are POSTed to {@code /internal/v1/events}
 * @param batchSize    deliveries claimed per poll
 * @param leaseDuration how long a claimed delivery is reserved for this instance before another may retry it
 */
@Validated
@ConfigurationProperties("mvm.outbox")
public record OutboxProperties(
        @NotBlank String source,
        Map<String, List<String>> subscribers,
        Map<String, String> endpoints,
        @Min(1) @Max(200) int batchSize,
        @NotNull Duration leaseDuration) {

    public OutboxProperties {
        subscribers = subscribers == null ? Map.of() : Map.copyOf(subscribers);
        endpoints = endpoints == null ? Map.of() : Map.copyOf(endpoints);
        batchSize = batchSize == 0 ? 20 : batchSize;
        leaseDuration = leaseDuration == null ? Duration.ofSeconds(30) : leaseDuration;
        for (List<String> names : subscribers.values()) {
            for (String name : names) {
                if (!endpoints.containsKey(name)) {
                    throw new IllegalStateException("mvm.outbox.endpoints." + name + " is not configured");
                }
            }
        }
    }
}
