package com.multivendor.marketplace.communication;

import com.multivendor.marketplace.shared.kernel.security.PlatformJwtValidators;
import com.multivendor.marketplace.shared.kernel.security.PlatformSecurityProperties;
import com.multivendor.marketplace.shared.kernel.security.Role;
import com.multivendor.marketplace.shared.kernel.security.TokenClaims;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * Postgres, plus a stand-in for the auth service's signing key: tokens minted here are verified by the
 * service exactly like real ones (signature, issuer, audience, expiry, token type).
 */
@TestConfiguration(proxyBeanMethods = false)
@org.springframework.context.annotation.Import(com.multivendor.marketplace.shared.test.TenantTestConfiguration.class)
public class CommunicationTestSupport {

    static final KeyPair KEYS = generate();
    static final NimbusJwtEncoder ENCODER = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(
            new RSAKey.Builder((RSAPublicKey) KEYS.getPublic()).privateKey((RSAPrivateKey) KEYS.getPrivate()).keyID("test").build())));

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
        return new PostgreSQLContainer("postgres:18-alpine");
    }

    @Bean
    JwtDecoder jwtDecoder(PlatformSecurityProperties properties) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey((RSAPublicKey) KEYS.getPublic())
                .signatureAlgorithm(SignatureAlgorithm.RS256).build();
        decoder.setJwtValidator(PlatformJwtValidators.create(properties));
        return decoder;
    }

    /** The test marketplace's own mail server; without one nothing is queued. The mail gateway itself is mocked. */
    static void mailServer(org.springframework.jdbc.core.simple.JdbcClient jdbc) {
        com.multivendor.marketplace.shared.kernel.tenant.TenantContext.run(com.multivendor.marketplace.shared.test.TestTenant.KEY,
                () -> jdbc.sql("""
                        insert into mail_settings (id, enabled, host, port, security, username, password_sealed, from_address, updated_at)
                        values (1, true, 'smtp.shop.test', 587, 'STARTTLS', 'no-reply@shop.test', 'unused', 'no-reply@shop.test', now())
                        on conflict (id) do nothing""").update());
    }

    static String userToken(UUID userId, Role... roles) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer("mvm-auth").subject(userId.toString())
                .audience(List.of("mvm-api")).issuedAt(now).expiresAt(now.plusSeconds(600))
                .claim(TokenClaims.TOKEN_TYPE, TokenClaims.TYPE_USER)
                .claim(TokenClaims.ROLES, Arrays.stream(roles).map(Role::name).toList())
                .claim("tid", com.multivendor.marketplace.shared.test.TestTenant.KEY)
                .build();
        return encode(claims);
    }

    static String serviceToken(String clientId, String scope) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer("mvm-auth").subject(clientId)
                .audience(List.of("mvm-internal")).issuedAt(now).expiresAt(now.plusSeconds(600))
                .claim(TokenClaims.TOKEN_TYPE, TokenClaims.TYPE_SERVICE)
                .claim(TokenClaims.SCOPE, scope)
                .build();
        return encode(claims);
    }

    private static String encode(JwtClaimsSet claims) {
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).keyId("test").type("JWT").build();
        return ENCODER.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    private static KeyPair generate() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
