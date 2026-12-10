package com.multivendor.marketplace.auth.web;

import com.multivendor.marketplace.auth.client.CommunicationCodesClient.Issued;
import com.multivendor.marketplace.auth.user.AccountCodes;
import com.multivendor.marketplace.auth.web.dto.AccountDtos.ForgotPasswordRequest;
import com.multivendor.marketplace.auth.web.dto.AccountDtos.ResetPasswordRequest;
import com.multivendor.marketplace.auth.web.dto.AccountDtos.VerifyEmailRequest;
import com.multivendor.marketplace.auth.web.dto.UserDtos.UserResponse;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Codes sent by email: resetting a forgotten password, and proving the account's email address. */
@RestController
@RequestMapping("/api/v1/auth")
public class AccountCodeController {

    private final AccountCodes codes;

    public AccountCodeController(AccountCodes codes) {
        this.codes = codes;
    }

    /**
     * Email a 6-digit code to reset the password (valid 10 minutes). The answer is the same whether or not an account
     * uses this address. Public.
     */
    @PostMapping("/password/forgot")
    @SecurityRequirements
    public ApiResponse<Void> forgotPassword(@Valid @RequestBody ForgotPasswordRequest body) {
        codes.forgotPassword(body.email());
        return ApiResponse.ok("If an account uses this email, a code to reset the password was sent to it.");
    }

    /**
     * Set a new password with the emailed code. Every device is signed out; sign in again with the new password.
     * 422 CODE_INVALID (wrong, expired or unknown email), 422 CODE_ATTEMPTS_EXCEEDED (5 wrong codes: request a new one). Public.
     */
    @PostMapping("/password/reset")
    @SecurityRequirements
    public ApiResponse<Void> resetPassword(@Valid @RequestBody ResetPasswordRequest body) {
        codes.resetPassword(body.email(), body.code(), body.newPassword());
        return ApiResponse.ok("Password reset. Please sign in with your new password.");
    }

    /**
     * Email a 6-digit code to the signed-in account's address (one a minute, five an hour). One is sent automatically
     * on registration. 409 EMAIL_ALREADY_VERIFIED. Signed-in user.
     */
    @PostMapping("/email-verification/send")
    public ApiResponse<Issued> sendVerification() {
        return ApiResponse.ok(codes.sendVerification(CurrentUser.require().id()), "Verification code sent.");
    }

    /** Confirm the email address with the code; the account then shows emailVerified = true. Signed-in user. */
    @PostMapping("/email-verification/confirm")
    public ApiResponse<UserResponse> confirmVerification(@Valid @RequestBody VerifyEmailRequest body) {
        return ApiResponse.ok(UserResponse.from(codes.confirmVerification(CurrentUser.require().id(), body.code())), "Email verified.");
    }
}
