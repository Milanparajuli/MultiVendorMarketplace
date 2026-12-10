package com.multivendor.marketplace.finance.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * @param payoutAccountCoolOff a payout account verified more recently than this is held for a second look
 */
@Validated
@ConfigurationProperties("mvm.finance")
public record FinanceProperties(@NotBlank String vendorUrl, @NotBlank String accountingUrl, @NotNull Duration payoutAccountCoolOff) {
}
