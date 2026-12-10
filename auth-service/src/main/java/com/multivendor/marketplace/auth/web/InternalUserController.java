package com.multivendor.marketplace.auth.web;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.security.Role;
import com.multivendor.marketplace.auth.authentication.AuthService;
import com.multivendor.marketplace.auth.user.UserService;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import com.multivendor.marketplace.auth.web.dto.UserDtos.RoleRequest;
import com.multivendor.marketplace.auth.web.dto.UserDtos.UserResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** User lookups and vendor-role changes for other services. Each operation needs its own scope. */
@RestController
@RequestMapping("/internal/v1/users")
@org.springframework.validation.annotation.Validated
@RequiredArgsConstructor
public class InternalUserController {

    private final UserService userService;
    private final AuthService authService;
    private final JdbcClient jdbc;

    /** Active accounts holding a marketplace staff role (ADMIN, MODERATOR, FINANCE), e.g. to notify finance. Scope auth.users.read. */
    @GetMapping("/by-role")
    @PreAuthorize("hasAuthority('SCOPE_auth.users.read')")
    @Transactional(readOnly = true)
    public ApiResponse<List<UUID>> withRole(@RequestParam @Pattern(regexp = "^(ADMIN|MODERATOR|FINANCE)$") String role) {
        return ApiResponse.ok(jdbc.sql("""
                        select u.id from users u join user_roles r on r.user_id = u.id
                        where r.role = :role and u.status = 'ACTIVE' order by u.id limit 200""")
                .param("role", role).query(UUID.class).list(), "Users listed.");
    }

    /** An account's id, email, name, status and roles. Scope auth.users.read. */
    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('SCOPE_auth.users.read')")
    public ApiResponse<UserResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(UserResponse.from(userService.get(id)), "User loaded.");
    }

    /** Find an account by email (exact match). Scope auth.users.read. */
    @GetMapping("/lookup")
    @PreAuthorize("hasAuthority('SCOPE_auth.users.read')")
    public ApiResponse<UserResponse> lookupByEmail(@RequestParam @NotBlank @Email @Size(max = 254) String email) {
        return ApiResponse.ok(UserResponse.from(userService.getByEmail(email)), "User loaded.");
    }

    /** Give an account VENDOR_OWNER or VENDOR_STAFF. Idempotent. Scope auth.vendor-roles. */
    @PostMapping("/{id}/roles")
    @PreAuthorize("hasAuthority('SCOPE_auth.vendor-roles')")
    public ApiResponse<UserResponse> grantRole(@PathVariable UUID id, @Valid @RequestBody RoleRequest body) {
        return ApiResponse.ok(UserResponse.from(userService.grantVendorRole(id, body.role())), "Role granted.");
    }

    /** Remove VENDOR_OWNER or VENDOR_STAFF from an account. Idempotent. Scope auth.vendor-roles. */
    @DeleteMapping("/{id}/roles/{role}")
    @PreAuthorize("hasAuthority('SCOPE_auth.vendor-roles')")
    public ApiResponse<UserResponse> revokeRole(@PathVariable UUID id, @PathVariable Role role) {
        return ApiResponse.ok(UserResponse.from(userService.revokeVendorRole(id, role)), "Role revoked.");
    }

    /** Sign out every session opened on one device; returns how many were ended (0 is not an error). Idempotent. Scope auth.sessions.revoke. */
    @PostMapping("/{id}/devices/{deviceId}/sign-out")
    @PreAuthorize("hasAuthority('SCOPE_auth.sessions.revoke')")
    public ApiResponse<Map<String, Integer>> signOutDevice(@PathVariable UUID id,
                                                           @PathVariable @Pattern(regexp = "^[A-Za-z0-9._:-]{8,64}$") String deviceId) {
        return ApiResponse.ok(Map.of("sessionsEnded", authService.signOutDevice(id, deviceId)), "Device signed out.");
    }
}
