package com.multivendor.marketplace.shared.kernel.security;

import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.error.CommonErrorCode;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Reads the authenticated user from the security context. */
public final class CurrentUser {

    private CurrentUser() {
    }

    /** The current user; fails with 401 if the request does not carry a user token. */
    public static AuthenticatedUser require() {
        return find().orElseThrow(() -> new BusinessException(CommonErrorCode.UNAUTHORIZED));
    }

    public static Optional<AuthenticatedUser> find() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            return Optional.empty();
        }
        boolean userToken = authentication.getAuthorities().stream()
                .anyMatch(a -> TokenClaims.AUTHORITY_USER.equals(a.getAuthority()));
        if (!userToken) {
            return Optional.empty();
        }
        UUID id;
        try {
            id = UUID.fromString(authentication.getName());
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
        Set<Role> roles = EnumSet.noneOf(Role.class);
        for (GrantedAuthority authority : authentication.getAuthorities()) {
            for (Role role : Role.values()) {
                if (role.authority().equals(authority.getAuthority())) {
                    roles.add(role);
                }
            }
        }
        return Optional.of(new AuthenticatedUser(id, roles));
    }

    /** The subject of the current token (a user id or a service client id), for audit records. */
    public static String actorOrSystem() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken || authentication.getName() == null) {
            return "system";
        }
        return authentication.getName();
    }
}
