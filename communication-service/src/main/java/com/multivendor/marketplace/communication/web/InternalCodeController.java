package com.multivendor.marketplace.communication.web;

import com.multivendor.marketplace.communication.code.CodePurpose;
import com.multivendor.marketplace.communication.code.OneTimeCodes;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * One-time codes for auth-service: email a code, then check one. The account change a code allows (resetting a
 * password, marking an email verified) stays in auth-service. Not routed by the gateway. Scope {@code communication.codes}.
 */
@RestController
@RequestMapping("/internal/v1/codes")
@PreAuthorize("hasAuthority('SCOPE_communication.codes')")
public class InternalCodeController {

    private final OneTimeCodes codes;

    public InternalCodeController(OneTimeCodes codes) {
        this.codes = codes;
    }

    /**
     * Create a code for the user and email it now. 429 CODE_RECENTLY_SENT within a minute of the last one, 429
     * CODE_SEND_LIMIT after 5 in an hour; 503 if the email could not be sent (no code is left behind then).
     */
    @PostMapping
    public ApiResponse<OneTimeCodes.Issued> send(@Valid @RequestBody SendRequest body) {
        return ApiResponse.ok(codes.send(body.purpose(), body.userId(), body.email(), body.fullName()), "Code sent.");
    }

    /** Use up the user's current code. 422 CODE_INVALID (wrong, expired or none), 422 CODE_ATTEMPTS_EXCEEDED (5 wrong). */
    @PostMapping("/verify")
    public ApiResponse<Void> verify(@Valid @RequestBody VerifyRequest body) {
        codes.verify(body.purpose(), body.userId(), body.code());
        return ApiResponse.ok("Code accepted.");
    }

    public record SendRequest(@NotNull CodePurpose purpose, @NotNull UUID userId, @NotBlank @Email @Size(max = 254) String email,
                              @Size(max = 120) String fullName) {
    }

    public record VerifyRequest(@NotNull CodePurpose purpose, @NotNull UUID userId,
                                @NotBlank @Pattern(regexp = "^[0-9]{6}$", message = "must be the 6-digit code") String code) {

        @Override
        public String toString() {
            return "VerifyRequest[purpose=" + purpose + ", userId=" + userId + ", code=***]";
        }
    }
}
