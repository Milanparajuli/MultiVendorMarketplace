package com.multivendor.marketplace.shared.kernel.security;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.List;

/**
 * How resource servers validate access tokens.
 *
 * @param issuer     the {@code iss} every token must carry
 * @param jwkSetUri  where the issuer publishes its public keys
 * @param audiences  a token is accepted if its {@code aud} contains at least one of these
 * @param clockSkew  tolerance for {@code exp}/{@code nbf} checks between machines
 */
@Validated
@ConfigurationProperties("mvm.security.jwt")
public record PlatformSecurityProperties(
        @NotBlank String issuer,
        String jwkSetUri,
        @NotEmpty List<String> audiences,
        Duration clockSkew) {

    public PlatformSecurityProperties {
        audiences = audiences == null ? List.of() : List.copyOf(audiences);
        clockSkew = clockSkew == null ? Duration.ofSeconds(30) : clockSkew;
    }
}
