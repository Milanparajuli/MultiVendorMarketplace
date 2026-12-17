package com.multivendor.marketplace.auth.web.dto;

import com.multivendor.marketplace.auth.user.StrongPassword;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Request and response bodies of the authentication endpoints. Secrets are masked in {@code toString}. */
public final class AuthDtos {

    /** E.164: optional +, 7 to 15 digits, no leading zero. */
    public static final String PHONE_PATTERN = "^\\+?[1-9][0-9]{6,14}$";
    /** Printable text without control characters. */
    public static final String NAME_PATTERN = "^[^\\p{Cntrl}]+$";

    private AuthDtos() {
    }

    public record RegisterRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Pattern(regexp = PHONE_PATTERN, message = "must be a valid phone number, e.g. +9779812345678") String phone,
            @NotBlank @Size(max = 120) @Pattern(regexp = NAME_PATTERN, message = "contains invalid characters") String fullName,
            @StrongPassword String password) {
        @Override
        public String toString() {
            return "RegisterRequest[email=" + email + ", password=***]";
        }
    }

    public record LoginRequest(
            @NotBlank @Size(max = 254) String email,
            @NotBlank @Size(max = 128) String password) {
        @Override
        public String toString() {
            return "LoginRequest[email=" + email + ", password=***]";
        }
    }

    /** The second step of sign-in: the challenge from /login and a code from the app (or a recovery code). */
    public record LoginCodeRequest(@NotBlank @Size(max = 128) String challengeToken, @NotBlank @Size(max = 20) String code) {
        @Override
        public String toString() {
            return "LoginCodeRequest[***]";
        }
    }

    /** /login when two-step sign-in is on: no session yet; send the code to /login/code within expiresIn seconds. */
    public record CodeNeededResponse(boolean twoStepRequired, String challengeToken, long expiresIn, String method) {
        @Override
        public String toString() {
            return "CodeNeededResponse[]";
        }
    }

    public record RefreshTokenRequest(@NotBlank @Size(max = 128) String refreshToken) {
        @Override
        public String toString() {
            return "RefreshTokenRequest[***]";
        }
    }

    public record AuthResponse(
            String accessToken,
            String tokenType,
            long expiresIn,
            String refreshToken,
            long refreshExpiresIn,
            UserDtos.UserResponse user) {
        @Override
        public String toString() {
            return "AuthResponse[user=" + user.id() + "]";
        }
    }

    public record ServiceTokenRequest(
            @NotBlank @Size(max = 100) String clientId,
            @NotBlank @Size(max = 256) String clientSecret) {
        @Override
        public String toString() {
            return "ServiceTokenRequest[clientId=" + clientId + ", clientSecret=***]";
        }
    }

    public record ServiceTokenResponse(String accessToken, String tokenType, long expiresIn) {
        @Override
        public String toString() {
            return "ServiceTokenResponse[expiresIn=" + expiresIn + "]";
        }
    }

}
