package com.multivendor.marketplace.shared.kernel.client;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Credentials and limits for calls from this service to other services' {@code /internal/**} endpoints.
 *
 * @param tokenUri       auth service endpoint that issues service tokens
 * @param clientId       this service's client id, registered in the auth service
 * @param clientSecret   this service's secret; supply it through the environment, never commit it
 * @param connectTimeout how long to wait for a connection
 * @param readTimeout    how long to wait for a response
 */
@Validated
@ConfigurationProperties("mvm.internal-client")
public record InternalClientProperties(
        @NotBlank String tokenUri,
        @NotBlank String clientId,
        @NotBlank String clientSecret,
        @NotNull Duration connectTimeout,
        @NotNull Duration readTimeout) {

    public InternalClientProperties {
        connectTimeout = connectTimeout == null ? Duration.ofSeconds(2) : connectTimeout;
        readTimeout = readTimeout == null ? Duration.ofSeconds(5) : readTimeout;
    }

    @Override
    public String toString() {
        return "InternalClientProperties[tokenUri=" + tokenUri + ", clientId=" + clientId + ", clientSecret=***]";
    }
}
