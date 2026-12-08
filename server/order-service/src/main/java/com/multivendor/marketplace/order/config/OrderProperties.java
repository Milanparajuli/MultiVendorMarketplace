package com.multivendor.marketplace.order.config;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.time.Duration;

/**
 * Order rules the Product Owner may change (guide 2.2).
 *
 * @param deliveryCharge    flat delivery charge per customer order, in rupees
 * @param paymentWindow     how long a prepaid order waits for full payment before it is cancelled
 * @param acceptanceWindow  how long a vendor has to accept or reject its part
 * @param reservationGrace  extra time inventory keeps an unpaid hold after the payment deadline, as a safety net
 * @param catalogUrl        catalog-service base URL (internal)
 * @param inventoryUrl      inventory-service base URL (internal)
 */
@Validated
@ConfigurationProperties("mvm.order")
public record OrderProperties(
        @NotNull @DecimalMin("0.00") BigDecimal deliveryCharge,
        @NotNull Duration paymentWindow,
        @NotNull Duration acceptanceWindow,
        @NotNull Duration reservationGrace,
        @NotBlank String catalogUrl,
        @NotBlank String inventoryUrl) {

    public OrderProperties {
        if (paymentWindow.plus(reservationGrace).compareTo(Duration.ofDays(7)) > 0) {
            throw new IllegalArgumentException("payment-window + reservation-grace must be at most 7 days (inventory's longest hold)");
        }
    }
}
