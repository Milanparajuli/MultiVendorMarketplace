package com.multivendor.marketplace.communication.client;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import java.util.UUID;
import java.util.List;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

/** Where to email a user. auth-service scope {@code auth.users.read}. */
@HttpExchange("/internal/v1/users")
public interface AuthUsersClient {

    @GetExchange("/{id}")
    ApiResponse<UserContact> get(@PathVariable UUID id);

    /** Active users of this marketplace holding the role (marketplace staff: ADMIN, MODERATOR, FINANCE). */
    @GetExchange("/by-role")
    ApiResponse<List<UUID>> withRole(@RequestParam String role);

    /** @param status ACTIVE or DISABLED (a disabled account is not emailed) */
    record UserContact(UUID id, String email, String fullName, String status) {

        public boolean active() {
            return "ACTIVE".equals(status);
        }
    }
}
