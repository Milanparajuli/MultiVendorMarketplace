package com.multivendor.marketplace.transfer.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * transfer-service's connections.
 *
 * @param inventoryUrl inventory-service base URL (internal)
 */
@Validated
@ConfigurationProperties("mvm.transfer")
public record TransferProperties(@NotBlank String inventoryUrl) {
}
