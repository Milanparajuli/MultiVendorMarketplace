package com.multivendor.marketplace.vendor.client;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.DeleteExchange;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

import java.util.Map;
import java.util.UUID;

/** auth-service's internal user API, as an HTTP interface client (scopes auth.users.read, auth.vendor-roles). */
@HttpExchange("/internal/v1/users")
interface AuthUsersApi {

    @GetExchange("/{userId}")
    ApiResponse<AuthClient.AuthUser> get(@PathVariable UUID userId);

    @GetExchange("/lookup")
    ApiResponse<AuthClient.AuthUser> lookup(@RequestParam String email);

    @PostExchange("/{userId}/roles")
    ApiResponse<AuthClient.AuthUser> grantRole(@PathVariable UUID userId, @RequestBody Map<String, String> body);

    @DeleteExchange("/{userId}/roles/{role}")
    ApiResponse<AuthClient.AuthUser> revokeRole(@PathVariable UUID userId, @PathVariable String role);
}
