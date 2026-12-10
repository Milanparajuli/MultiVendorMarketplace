package com.multivendor.marketplace.vendor.client;

import com.multivendor.marketplace.shared.kernel.client.InternalRestClientFactory;
import com.multivendor.marketplace.shared.kernel.client.InternalResponses;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.Role;
import com.multivendor.marketplace.vendor.config.VendorProperties;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Calls the auth service's internal API with this service's own token. Role changes are idempotent,
 * so a retried request after a failure is safe.
 */
@Component
public class AuthClient {

    private static final String USER_NOT_FOUND = "USER_NOT_FOUND";

    private final AuthUsersApi api;

    public AuthClient(InternalRestClientFactory factory, VendorProperties properties) {
        this.api = factory.createClient(properties.authUrl(), AuthUsersApi.class);
    }

    public AuthUser getUser(UUID userId) {
        return InternalResponses.data(api.get(userId));
    }

    /** The account registered with this email, or empty if there is none. */
    public Optional<AuthUser> findByEmail(String email) {
        try {
            return Optional.of(InternalResponses.data(api.lookup(email)));
        } catch (BusinessException ex) {
            if (USER_NOT_FOUND.equals(ex.getErrorCode().code())) {
                return Optional.empty();
            }
            throw ex;
        }
    }

    public void grantRole(UUID userId, Role role) {
        InternalResponses.data(api.grantRole(userId, Map.of("role", role.name())));
    }

    public void revokeRole(UUID userId, Role role) {
        InternalResponses.data(api.revokeRole(userId, role.name()));
    }

    /** The parts of an auth-service user this service needs. */
    public record AuthUser(UUID id, String email, String fullName, String status, List<String> roles) {
        public boolean isActive() {
            return "ACTIVE".equals(status);
        }
    }
}
