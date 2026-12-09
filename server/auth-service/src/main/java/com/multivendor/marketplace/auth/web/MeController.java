package com.multivendor.marketplace.auth.web;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.auth.user.UserService;
import com.multivendor.marketplace.auth.web.dto.UserDtos.ChangePasswordRequest;
import com.multivendor.marketplace.auth.web.dto.UserDtos.UpdateProfileRequest;
import com.multivendor.marketplace.auth.web.dto.UserDtos.UserResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The signed-in user's own account. */
@RestController
@RequestMapping("/api/v1/users/me")
@RequiredArgsConstructor
public class MeController {

    private final UserService userService;

    /** The signed-in account. */
    @GetMapping
    public ApiResponse<UserResponse> me() {
        return ApiResponse.ok(UserResponse.from(userService.get(CurrentUser.require().id())), "Profile loaded.");
    }

    /** Change the signed-in account's name or phone number. */
    @PatchMapping
    public ApiResponse<UserResponse> updateProfile(@Valid @RequestBody UpdateProfileRequest body) {
        var user = userService.updateProfile(CurrentUser.require().id(), body.fullName(), body.phone());
        return ApiResponse.ok(UserResponse.from(user), "Profile updated.");
    }

    /** Change the password. Needs the current password; signs out every other session. */
    @PostMapping("/password")
    public ApiResponse<Void> changePassword(@Valid @RequestBody ChangePasswordRequest body) {
        userService.changePassword(CurrentUser.require().id(), body.currentPassword(), body.newPassword());
        return ApiResponse.ok("Password changed; other sessions have been signed out.");
    }
}
