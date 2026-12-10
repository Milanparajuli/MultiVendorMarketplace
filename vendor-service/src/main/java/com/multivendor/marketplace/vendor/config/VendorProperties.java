package com.multivendor.marketplace.vendor.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * @param authUrl          base URL of the auth service (internal network)
 * @param communicationUrl base URL of the communication service, which emails team invitations
 * @param agreementVersion the vendor agreement version applicants must accept
 */
@Validated
@ConfigurationProperties("mvm.vendor")
public record VendorProperties(@NotBlank String authUrl, @NotBlank String communicationUrl, @NotBlank String agreementVersion) {
}
