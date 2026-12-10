package com.multivendor.marketplace.auth.token;

import com.multivendor.marketplace.shared.kernel.security.PlatformSecurityProperties;
import com.multivendor.marketplace.shared.kernel.security.Role;
import com.multivendor.marketplace.shared.kernel.security.TokenClaims;
import com.multivendor.marketplace.auth.config.AuthProperties;
import com.multivendor.marketplace.auth.config.SigningKeys;
import com.multivendor.marketplace.auth.user.User;
import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Signs access tokens. Signing algorithm, issuer, audience and claims are fixed here and nowhere else. */
@Component
@RequiredArgsConstructor
public class TokenIssuer {

    public static final String AUDIENCE_API = "mvm-api";
    public static final String AUDIENCE_INTERNAL = "mvm-internal";

    private final JwtEncoder jwtEncoder;
    private final SigningKeys signingKeys;
    private final PlatformSecurityProperties securityProperties;
    private final AuthProperties authProperties;
    private final Clock clock;

    public IssuedToken issueUserToken(User user) {
        // Platform rights are never carried into a marketplace, and marketplace rights never onto the platform.
        boolean platform = com.multivendor.marketplace.shared.kernel.tenant.TenantContext.isPlatform();
        List<String> roles = user.getRoles().stream().filter(r -> platform == (r == Role.SUPER_ADMIN)).map(Role::name).sorted().toList();
        Instant now = clock.instant();
        Duration ttl = authProperties.accessTokenTtl();
        JwtClaimsSet claims = baseClaims(user.getId().toString(), AUDIENCE_API, now, ttl)
                .claim(TokenClaims.TOKEN_TYPE, TokenClaims.TYPE_USER)
                // The marketplace the user signed in to; every service refuses the token elsewhere.
                .claim(com.multivendor.marketplace.shared.kernel.tenant.TenantContext.CLAIM, java.util.Objects.requireNonNull(
                        com.multivendor.marketplace.shared.kernel.tenant.TenantContext.current(), "user tokens are issued inside a marketplace"))
                .claim(TokenClaims.ROLES, roles)
                .build();
        return new IssuedToken(encode(claims), ttl.toSeconds());
    }

    public IssuedToken issueServiceToken(String clientId, List<String> scopes) {
        Instant now = clock.instant();
        Duration ttl = authProperties.serviceTokenTtl();
        JwtClaimsSet claims = baseClaims(clientId, AUDIENCE_INTERNAL, now, ttl)
                .claim(TokenClaims.TOKEN_TYPE, TokenClaims.TYPE_SERVICE)
                .claim(TokenClaims.SCOPE, String.join(" ", scopes))
                .build();
        return new IssuedToken(encode(claims), ttl.toSeconds());
    }

    private JwtClaimsSet.Builder baseClaims(String subject, String audience, Instant now, Duration ttl) {
        return JwtClaimsSet.builder()
                .issuer(securityProperties.issuer())
                .subject(subject)
                .audience(List.of(audience))
                .issuedAt(now)
                .notBefore(now)
                .expiresAt(now.plus(ttl))
                .id(UUID.randomUUID().toString());
    }

    private String encode(JwtClaimsSet claims) {
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).keyId(signingKeys.keyId()).type("JWT").build();
        return jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    public record IssuedToken(String value, long expiresInSeconds) {
        @Override
        public String toString() {
            return "IssuedToken[expiresInSeconds=" + expiresInSeconds + "]";
        }
    }
}
