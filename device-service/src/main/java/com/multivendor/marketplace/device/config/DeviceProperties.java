package com.multivendor.marketplace.device.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** @param authUrl base URL of auth-service (internal network), used to end a device's sessions */
@Validated
@ConfigurationProperties("mvm.device")
public record DeviceProperties(@NotBlank String authUrl) {
}
