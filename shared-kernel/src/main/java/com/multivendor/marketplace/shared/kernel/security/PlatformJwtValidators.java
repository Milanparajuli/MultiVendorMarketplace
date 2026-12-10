package com.multivendor.marketplace.shared.kernel.security;

import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;

import java.util.List;
import java.util.Objects;

/** The checks every service applies to every token, in addition to the signature. */
public final class PlatformJwtValidators {

    private PlatformJwtValidators() {
    }

    public static OAuth2TokenValidator<Jwt> create(PlatformSecurityProperties properties) {
        List<String> accepted = properties.audiences();
        return new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(properties.clockSkew()),
                new JwtIssuerValidator(properties.issuer()),
                new JwtClaimValidator<List<String>>(JwtClaimNames.AUD,
                        aud -> aud != null && aud.stream().anyMatch(accepted::contains)),
                new JwtClaimValidator<Object>(JwtClaimNames.EXP, Objects::nonNull),
                new JwtClaimValidator<Object>(JwtClaimNames.SUB, sub -> sub instanceof String s && !s.isBlank()),
                new JwtClaimValidator<Object>(TokenClaims.TOKEN_TYPE,
                        type -> TokenClaims.TYPE_USER.equals(type) || TokenClaims.TYPE_SERVICE.equals(type)));
    }
}
