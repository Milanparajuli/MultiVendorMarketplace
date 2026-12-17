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
    private final com.multivendor.marketplace.auth.user.AccountDeletion deletion;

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

    /** Sets or removes the profile photo (upload it first, see /api/v1/files). */
    @org.springframework.web.bind.annotation.PutMapping("/avatar")
    public ApiResponse<UserResponse> avatar(@Valid @RequestBody com.multivendor.marketplace.auth.web.dto.UserDtos.AvatarRequest body) {
        var user = userService.changeAvatar(CurrentUser.require().id(), body.url());
        return ApiResponse.ok(UserResponse.from(user), "Photo updated.");
    }

    /**
     * Close this account for good (customers only). Needs the password. Refused while an order, return or refund is
     * under way, or while the account works for a store or the marketplace. Orders and invoices are kept without the
     * customer's name; addresses, cart, wishlist and alerts are removed; reviews and questions stay, anonymised.
     */
    @PostMapping("/deletion")
    public ApiResponse<Void> deleteAccount(@Valid @RequestBody com.multivendor.marketplace.auth.web.dto.UserDtos.DeleteAccountRequest body) {
        deletion.deleteOwn(CurrentUser.require().id(), body.password());
        return ApiResponse.ok("Your account has been closed.");
    }

    /** What the marketplace's accounts hold about you, to download (the profile part of "download my data"). */
    @GetMapping("/export")
    public ApiResponse<com.multivendor.marketplace.auth.web.dto.UserDtos.AccountExport> export() {
        var user = userService.get(CurrentUser.require().id());
        return ApiResponse.ok(com.multivendor.marketplace.auth.web.dto.UserDtos.AccountExport.from(user), "Your account data.");
    }

    /** Change the password. Needs the current password; signs out every other session. */
    @PostMapping("/password")
    public ApiResponse<Void> changePassword(@Valid @RequestBody ChangePasswordRequest body) {
        userService.changePassword(CurrentUser.require().id(), body.currentPassword(), body.newPassword());
        return ApiResponse.ok("Password changed; other sessions have been signed out.");
    }
}
