package com.multivendor.marketplace.device.client;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

import java.util.Map;
import java.util.UUID;

/** auth-service's session API (scope auth.sessions.revoke), as an HTTP interface client. */
@HttpExchange("/internal/v1/users")
public interface AuthSessionsClient {

    @PostExchange("/{userId}/devices/{deviceId}/sign-out")
    ApiResponse<Map<String, Integer>> signOutDevice(@PathVariable UUID userId, @PathVariable String deviceId);
}
