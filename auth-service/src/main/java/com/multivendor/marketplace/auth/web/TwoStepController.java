package com.multivendor.marketplace.auth.web;

import com.multivendor.marketplace.auth.twofactor.TwoStepAccount;
import com.multivendor.marketplace.auth.twofactor.TwoStepSignIn;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Two-step sign-in for the signed-in account (any role): an authenticator app code after the password.
 * Start (password) → scan the QR or type the key → enable (a code) → keep the recovery codes.
 */
@RestController
@RequestMapping("/api/v1/users/me/two-step")
public class TwoStepController {

    private final TwoStepAccount account;

    public TwoStepController(TwoStepAccount account) {
        this.account = account;
    }

    @GetMapping
    public ApiResponse<TwoStepSignIn.Status> status() {
        return ApiResponse.ok(account.status(CurrentUser.require().id()), "Two-step sign-in status.");
    }

    /** A new secret for the authenticator app (key and otpauth link for a QR code). Nothing changes until /enable. */
    @PostMapping("/setup")
    public ResponseEntity<ApiResponse<TwoStepSignIn.Setup>> start(@Valid @RequestBody StartRequest body) {
        return noStore(account.start(CurrentUser.require().id(), body.password(), body.label()), "Add this to your authenticator app.");
    }

    /** Emails a code; send it to /enable to turn two-step sign-in by email on. */
    @PostMapping("/email")
    public ApiResponse<Void> startEmail(@Valid @RequestBody PasswordRequest body) {
        account.startEmail(CurrentUser.require().id(), body.password());
        return ApiResponse.ok("We emailed you a code.");
    }

    /** Email method only: a new code, to turn it off or to renew recovery codes. */
    @PostMapping("/email-code")
    public ApiResponse<Void> emailCode() {
        account.emailCode(CurrentUser.require().id());
        return ApiResponse.ok("We emailed you a code.");
    }

    /** Turns it on with a code from the app. The answer holds ten recovery codes, shown only this once. */
    @PostMapping("/enable")
    public ResponseEntity<ApiResponse<RecoveryCodes>> enable(@Valid @RequestBody CodeRequest body) {
        return noStore(new RecoveryCodes(account.enable(CurrentUser.require().id(), body.code())),
                "Two-step sign-in is on. Keep the recovery codes somewhere safe.");
    }

    @PostMapping("/disable")
    public ApiResponse<Void> disable(@Valid @RequestBody ConfirmRequest body) {
        account.disable(CurrentUser.require().id(), body.password(), body.code());
        return ApiResponse.ok("Two-step sign-in is off.");
    }

    /** Ten new recovery codes; the old ones stop working. */
    @PostMapping("/recovery-codes")
    public ResponseEntity<ApiResponse<RecoveryCodes>> renew(@Valid @RequestBody ConfirmRequest body) {
        return noStore(new RecoveryCodes(account.renewRecoveryCodes(CurrentUser.require().id(), body.password(), body.code())),
                "New recovery codes. The old ones no longer work.");
    }

    private static <T> ResponseEntity<ApiResponse<T>> noStore(T data, String message) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.ok(data, message));
    }

    /** @param label the name the app shows, normally the marketplace's */
    public record StartRequest(@NotBlank @Size(max = 128) String password, @Size(max = 60) String label) {
        @Override
        public String toString() {
            return "StartRequest[***]";
        }
    }

    public record PasswordRequest(@NotBlank @Size(max = 128) String password) {
        @Override
        public String toString() {
            return "PasswordRequest[***]";
        }
    }

    public record CodeRequest(@NotBlank @Size(max = 20) String code) {
    }

    /** @param code from the app, or a recovery code */
    public record ConfirmRequest(@NotBlank @Size(max = 128) String password, @NotBlank @Size(max = 20) String code) {
        @Override
        public String toString() {
            return "ConfirmRequest[***]";
        }
    }

    public record RecoveryCodes(List<String> codes) {
    }
}
