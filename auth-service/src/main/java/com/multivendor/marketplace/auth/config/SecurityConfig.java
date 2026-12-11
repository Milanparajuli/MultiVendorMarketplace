package com.multivendor.marketplace.auth.config;

import com.multivendor.marketplace.shared.kernel.security.ApiSecurity;
import com.multivendor.marketplace.shared.kernel.security.PlatformJwtValidators;
import com.multivendor.marketplace.shared.kernel.security.PlatformSecurityProperties;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.web.SecurityFilterChain;

import java.nio.file.Path;

@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

    @Bean
    SecurityFilterChain apiSecurityFilterChain(HttpSecurity http, ApiSecurity apiSecurity) throws Exception {
        return apiSecurity.build(http, registry -> registry
                .requestMatchers(HttpMethod.POST,
                        "/api/v1/auth/register", "/api/v1/auth/login", "/api/v1/auth/login/code", "/api/v1/auth/refresh", "/api/v1/auth/logout",
                        "/api/v1/auth/password/forgot", "/api/v1/auth/password/reset")
                .permitAll()
                .requestMatchers(HttpMethod.GET, "/.well-known/jwks.json").permitAll()
                // Authenticated by the client secret in the body; reachable only on the internal network.
                .requestMatchers(HttpMethod.POST, "/internal/v1/auth/service-token").permitAll());
    }

    @Bean
    SigningKeys signingKeys(AuthProperties properties) {
        return SigningKeys.load(Path.of(properties.signingKeyPath()));
    }

    @Bean
    JwtEncoder jwtEncoder(SigningKeys keys) {
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(keys.rsaKey())));
    }

    /** The auth service checks its own tokens with the key in memory instead of fetching its own JWKS. */
    @Bean
    JwtDecoder jwtDecoder(SigningKeys keys, PlatformSecurityProperties properties) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(keys.publicKey())
                .signatureAlgorithm(SignatureAlgorithm.RS256)
                .build();
        decoder.setJwtValidator(PlatformJwtValidators.create(properties));
        return decoder;
    }

    /** BCrypt (cost 10) behind a delegating encoder, so the algorithm can be upgraded without a migration. */
    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }
}
