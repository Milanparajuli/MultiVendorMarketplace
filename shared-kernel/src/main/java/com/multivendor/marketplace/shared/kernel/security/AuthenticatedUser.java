package com.multivendor.marketplace.shared.kernel.security;

import java.util.Set;
import java.util.UUID;

/** The user behind the current request, as stated by a validated user access token. */
public record AuthenticatedUser(UUID id, Set<Role> roles) {

    public AuthenticatedUser {
        roles = Set.copyOf(roles);
    }

    public boolean hasRole(Role role) {
        return roles.contains(role);
    }

    public boolean hasAnyRole(Role... candidates) {
        for (Role role : candidates) {
            if (roles.contains(role)) {
                return true;
            }
        }
        return false;
    }
}
