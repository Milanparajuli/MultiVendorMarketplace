package com.multivendor.marketplace.shared.kernel.security;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Maps a validated token to authorities. User tokens get {@code TOKEN_USER} plus one {@code ROLE_*} per
 * known role; service tokens get {@code TOKEN_SERVICE} plus {@code SCOPE_*}. Roles are never taken from
 * service tokens, and unknown role names are ignored, so a token can only grant what {@link Role} defines.
 */
public class PlatformJwtAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    private static final Set<String> KNOWN_ROLES = EnumSet.allOf(Role.class).stream().map(Enum::name).collect(Collectors.toUnmodifiableSet());

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        List<GrantedAuthority> authorities = new ArrayList<>();
        String type = jwt.getClaimAsString(TokenClaims.TOKEN_TYPE);
        if (TokenClaims.TYPE_USER.equals(type)) {
            authorities.add(new SimpleGrantedAuthority(TokenClaims.AUTHORITY_USER));
            List<String> roles = jwt.getClaimAsStringList(TokenClaims.ROLES);
            if (roles != null) {
                roles.stream().filter(KNOWN_ROLES::contains)
                        .forEach(role -> authorities.add(new SimpleGrantedAuthority("ROLE_" + role)));
            }
        } else if (TokenClaims.TYPE_SERVICE.equals(type)) {
            authorities.add(new SimpleGrantedAuthority(TokenClaims.AUTHORITY_SERVICE));
            String scope = jwt.getClaimAsString(TokenClaims.SCOPE);
            if (scope != null) {
                Arrays.stream(scope.split(" ")).filter(s -> !s.isBlank())
                        .forEach(s -> authorities.add(new SimpleGrantedAuthority("SCOPE_" + s)));
            }
        }
        return new JwtAuthenticationToken(jwt, authorities, jwt.getSubject());
    }
}
