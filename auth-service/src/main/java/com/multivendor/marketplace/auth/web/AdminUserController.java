package com.multivendor.marketplace.auth.web;

import org.springframework.web.bind.annotation.ResponseStatus;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.api.PageResponse;
import com.multivendor.marketplace.shared.persistence.Pages;
import com.multivendor.marketplace.shared.persistence.QueryPage;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.shared.kernel.security.Role;
import com.multivendor.marketplace.auth.user.UserQueryService;
import com.multivendor.marketplace.auth.user.UserService;
import com.multivendor.marketplace.auth.user.UserStatus;
import com.multivendor.marketplace.auth.web.dto.UserDtos.AdminCreateUserRequest;
import com.multivendor.marketplace.auth.web.dto.UserDtos.ChangeStatusRequest;
import com.multivendor.marketplace.auth.web.dto.UserDtos.ReplaceRolesRequest;
import com.multivendor.marketplace.auth.web.dto.UserDtos.UserResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/users")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminUserController {

    private static final Set<String> SORTABLE = Set.of("createdAt", "email", "fullName", "lastLoginAt");

    private final UserService userService;
    private final UserQueryService userQueryService;
    private final com.multivendor.marketplace.auth.twofactor.TwoStepAccount twoStep;

    /** Search accounts by email or name, filter by status or role. Paged; sort by createdAt, email or fullName. ADMIN only. */
    @GetMapping
    public ApiResponse<PageResponse<UserResponse>> search(
            @RequestParam(required = false) @Size(max = 100) String q,
            @RequestParam(required = false) UserStatus status,
            @RequestParam(required = false) Role role,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String sort) {
        var pageable = Pages.request(page, size, sort, SORTABLE, Sort.by(Sort.Direction.DESC, "createdAt"));
        return ApiResponse.ok(userQueryService.search(q, status, role, QueryPage.of(pageable)), "Users loaded.");
    }

    /** One account with its roles. ADMIN only. */
    @GetMapping("/{id}")
    public ApiResponse<UserResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(UserResponse.from(userService.get(id)), "User loaded.");
    }

    /** Create a staff or customer account (roles CUSTOMER, MODERATOR, FINANCE, ADMIN; vendor roles come from vendor onboarding). ADMIN only. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseEntity<ApiResponse<UserResponse>> create(@Valid @RequestBody AdminCreateUserRequest body) {
        var user = userService.createByAdmin(CurrentUser.require().id(), body.email(), body.phone(), body.fullName(),
                body.password(), body.roles());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(UserResponse.from(user), "User created."));
    }

    /** Enable or disable an account; disabling signs it out everywhere. Admins cannot change their own status. ADMIN only. */
    /** Whether an account has two-step sign-in on (shown on the account's page). */
    @GetMapping("/{id}/two-step")
    public ApiResponse<com.multivendor.marketplace.auth.twofactor.TwoStepSignIn.Status> twoStep(@PathVariable UUID id) {
        return ApiResponse.ok(twoStep.status(id), "Two-step sign-in status.");
    }

    /** Turns two-step sign-in off for someone who lost their phone and recovery codes. They can set it up again. */
    @org.springframework.web.bind.annotation.DeleteMapping("/{id}/two-step")
    public ApiResponse<Void> resetTwoStep(@PathVariable UUID id) {
        twoStep.reset(id);
        return ApiResponse.ok("Two-step sign-in is off for this account. Ask them to set it up again.");
    }

    @PatchMapping("/{id}/status")
    public ApiResponse<UserResponse> changeStatus(@PathVariable UUID id, @Valid @RequestBody ChangeStatusRequest body) {
        var user = userService.changeStatus(CurrentUser.require().id(), id, body.status(), body.reason());
        return ApiResponse.ok(UserResponse.from(user), "User status updated.");
    }

    /** Replace an account's staff roles. Admins cannot change their own roles. ADMIN only. */
    @PutMapping("/{id}/roles")
    public ApiResponse<UserResponse> replaceRoles(@PathVariable UUID id, @Valid @RequestBody ReplaceRolesRequest body) {
        var user = userService.replaceRoles(CurrentUser.require().id(), id, body.roles(), body.reason());
        return ApiResponse.ok(UserResponse.from(user), "User roles updated.");
    }
}
