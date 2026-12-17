package com.multivendor.marketplace.order.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;


/**
 * order-service's connections. The order rules (delivery charge, payment and acceptance windows, hold grace) are
 * each marketplace's own settings, set by the super-admin in tenant-service ({@code Setting.ORDER_*}).
 *
 * @param catalogUrl        catalog-service base URL (internal)
 * @param inventoryUrl      inventory-service base URL (internal)
 */
@Validated
@ConfigurationProperties("mvm.order")
public record OrderProperties(
        @NotBlank String catalogUrl,
        @NotBlank String inventoryUrl,
        @NotBlank String paymentUrl) {
}
