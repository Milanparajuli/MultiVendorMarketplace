package com.multivendor.marketplace.auth.web.dto;

import com.multivendor.marketplace.shared.kernel.security.Role;
import com.multivendor.marketplace.auth.user.StrongPassword;
import com.multivendor.marketplace.auth.user.User;
import com.multivendor.marketplace.auth.user.UserRow;
import com.multivendor.marketplace.auth.user.UserStatus;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.multivendor.marketplace.auth.web.dto.AuthDtos.NAME_PATTERN;
import static com.multivendor.marketplace.auth.web.dto.AuthDtos.PHONE_PATTERN;

public final class UserDtos {

    private UserDtos() {
    }

    public record UpdateProfileRequest(
            @NotBlank @Size(max = 120) @Pattern(regexp = NAME_PATTERN, message = "contains invalid characters") String fullName,
            @Pattern(regexp = PHONE_PATTERN, message = "must be a valid phone number, e.g. +9779812345678") String phone) {
    }

    /** @param url from POST /api/v1/files/profiles; null removes the photo */
    public record AvatarRequest(
            @Size(max = 300) @Pattern(regexp = "^/api/gw/files/[0-9a-f-]{36}/profiles/[0-9a-f-]{36}\\.(png|jpg|webp)$") String url) {
    }

    public record ChangePasswordRequest(
            @NotBlank @Size(max = 128) String currentPassword,
            @StrongPassword String newPassword) {
        @Override
        public String toString() {
            return "ChangePasswordRequest[***]";
        }
    }

    public record AdminCreateUserRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @Pattern(regexp = PHONE_PATTERN, message = "must be a valid phone number, e.g. +9779812345678") String phone,
            @NotBlank @Size(max = 120) @Pattern(regexp = NAME_PATTERN, message = "contains invalid characters") String fullName,
            @StrongPassword String password,
            @NotEmpty Set<@NotNull Role> roles) {
        @Override
        public String toString() {
            return "AdminCreateUserRequest[email=" + email + ", roles=" + roles + ", password=***]";
        }
    }

    public record ChangeStatusRequest(
            @NotNull UserStatus status,
            @NotBlank @Size(max = 500) String reason) {
    }

    public record ReplaceRolesRequest(
            @NotEmpty Set<@NotNull Role> roles,
            @NotBlank @Size(max = 500) String reason) {
    }

    public record RoleRequest(@NotNull Role role) {
    }

    public record UserResponse(
            UUID id,
            String email,
            String phone,
            String fullName,
            UserStatus status,
            List<Role> roles,
            Instant lastLoginAt,
            Instant createdAt,
            boolean emailVerified,
            String avatarUrl) {

        public static UserResponse from(User user) {
            return new UserResponse(user.getId(), user.getEmail(), user.getPhone(), user.getFullName(), user.getStatus(),
                    user.getRoles().stream().sorted().toList(), user.getLastLoginAt(), user.getCreatedAt(), user.isEmailVerified(), user.getAvatarUrl());
        }

        public static UserResponse from(UserRow row) {
            return new UserResponse(row.id(), row.email(), row.phone(), row.fullName(), row.status(),
                    row.roles().stream().map(Role::valueOf).sorted().toList(), row.lastLoginAt(), row.createdAt(), row.emailVerifiedAt() != null, null);
        }
    }

    public record DeleteAccountRequest(@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 128) String password) {

        @Override
        public String toString() {
            return "DeleteAccountRequest[password=***]";
        }
    }

    /** The account part of "download my data". */
    public record AccountExport(UUID id, String email, String phone, String fullName, List<Role> roles, Instant createdAt,
                                Instant lastLoginAt, Instant emailVerifiedAt, Instant passwordChangedAt) {

        public static AccountExport from(User u) {
            return new AccountExport(u.getId(), u.getEmail(), u.getPhone(), u.getFullName(), u.getRoles().stream().sorted().toList(),
                    u.getCreatedAt(), u.getLastLoginAt(), u.getEmailVerifiedAt(), u.getPasswordChangedAt());
        }
    }
}
