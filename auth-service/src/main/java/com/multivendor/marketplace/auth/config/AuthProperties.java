package com.multivendor.marketplace.auth.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * @param signingKeyPath      PKCS#8 PEM file holding the RSA private key (2048 bits or more) that signs tokens
 * @param accessTokenTtl      lifetime of user access tokens; keep short, they cannot be revoked
 * @param refreshTokenTtl     lifetime of each refresh token (renewed on every rotation)
 * @param sessionMaxLifetime  absolute cap on a login session, however often it is refreshed
 * @param serviceTokenTtl     lifetime of service (machine-to-machine) tokens
 * @param maxFailedLogins     wrong passwords in a row before the account is locked
 * @param lockoutDuration     how long the lock lasts
 * @param serviceClients      services allowed to obtain service tokens, by client id
 * @param communicationUrl    communication-service, which emails and checks one-time codes
 * @param orderUrl            order-service, asked whether a customer closing their account has orders under way
 */
@Validated
@ConfigurationProperties("mvm.auth")
public record AuthProperties(
        @NotBlank String signingKeyPath,
        @NotNull Duration accessTokenTtl,
        @NotNull Duration refreshTokenTtl,
        @NotNull Duration sessionMaxLifetime,
        @NotNull Duration serviceTokenTtl,
        @Min(1) int maxFailedLogins,
        @NotNull Duration lockoutDuration,
        @Valid BootstrapAdmin bootstrapAdmin,
        @Valid Map<String, ServiceClient> serviceClients,
        @NotBlank String communicationUrl,
        @NotBlank String orderUrl) {

    public AuthProperties {
        serviceClients = serviceClients == null ? Map.of() : Map.copyOf(serviceClients);
    }

    /** First administrator, created at start-up only while no administrator exists. Leave blank to skip. */
    public record BootstrapAdmin(String email, String password, String fullName) {
        @Override
        public String toString() {
            return "BootstrapAdmin[email=" + email + ", password=***]";
        }
    }

    /** @param secret at least 32 characters; generate with {@code openssl rand -base64 48} */
    public record ServiceClient(@NotBlank @Size(min = 32, max = 256) String secret, @NotEmpty List<String> scopes) {
        public ServiceClient {
            scopes = scopes == null ? List.of() : List.copyOf(scopes);
        }

        @Override
        public String toString() {
            return "ServiceClient[scopes=" + scopes + ", secret=***]";
        }
    }
}
