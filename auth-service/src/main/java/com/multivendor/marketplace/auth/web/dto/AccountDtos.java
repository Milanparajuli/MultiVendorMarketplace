package com.multivendor.marketplace.auth.web.dto;

import com.multivendor.marketplace.auth.user.StrongPassword;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Requests for emailed one-time codes. A code is 6 digits. */
public final class AccountDtos {

    private static final String CODE = "^[0-9]{6}$";

    private AccountDtos() {
    }

    public record ForgotPasswordRequest(@NotBlank @Email @Size(max = 254) String email) {
    }

    public record ResetPasswordRequest(@NotBlank @Email @Size(max = 254) String email,
                                       @NotBlank @Pattern(regexp = CODE, message = "must be the 6-digit code from the email") String code,
                                       @StrongPassword String newPassword) {

        @Override
        public String toString() {
            return "ResetPasswordRequest[email=" + email + ", code=***, newPassword=***]";
        }
    }

    public record VerifyEmailRequest(@NotBlank @Pattern(regexp = CODE, message = "must be the 6-digit code from the email") String code) {
    }
}
