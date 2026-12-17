package com.multivendor.marketplace.auth.web;

import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import org.springframework.web.bind.annotation.ResponseStatus;
import com.multivendor.marketplace.auth.twofactor.TwoStepSignIn;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.auth.authentication.AuthService;
import com.multivendor.marketplace.auth.authentication.AuthTokens;
import com.multivendor.marketplace.auth.authentication.SignInResult;
import com.multivendor.marketplace.auth.web.dto.AuthDtos.CodeNeededResponse;
import com.multivendor.marketplace.auth.web.dto.AuthDtos.LoginCodeRequest;
import com.multivendor.marketplace.auth.web.dto.AuthDtos.AuthResponse;
import com.multivendor.marketplace.auth.web.dto.AuthDtos.LoginRequest;
import com.multivendor.marketplace.auth.web.dto.AuthDtos.RefreshTokenRequest;
import com.multivendor.marketplace.auth.web.dto.AuthDtos.RegisterRequest;
import com.multivendor.marketplace.auth.web.dto.UserDtos.UserResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final com.multivendor.marketplace.auth.user.AccountCodes accountCodes;

    /**
     * Create a customer account and sign in. Returns an access token (15 minutes) and a refresh token. A code to confirm
     * the email address is sent to it (see /email-verification/confirm). Public.
     */
    @PostMapping("/register")
    @SecurityRequirements
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseEntity<ApiResponse<AuthResponse>> register(@Valid @RequestBody RegisterRequest body, HttpServletRequest request) {
        AuthTokens tokens = authService.register(body.email(), body.phone(), body.fullName(), body.password(), ClientInfo.from(request));
        accountCodes.sendVerificationQuietly(tokens.user().getId());
        return tokenResponse(HttpStatus.CREATED, tokens, "Account created. We sent a code to your email to confirm it.");
    }

    /**
     * Sign in with email and password. Five wrong passwords (or codes) lock the account for 15 minutes; the gateway also
     * rate-limits this endpoint per IP. When the account has two-step sign-in on, the answer is not a session but
     * {@code {twoStepRequired: true, challengeToken, expiresIn}}: send the code to /login/code. Public.
     */
    @PostMapping("/login")
    @SecurityRequirements
    public ResponseEntity<? extends ApiResponse<?>> login(@Valid @RequestBody LoginRequest body, HttpServletRequest request) {
        return switch (authService.login(body.email(), body.password(), ClientInfo.from(request))) {
            case AuthTokens tokens -> tokenResponse(HttpStatus.OK, tokens, "Signed in.");
            case SignInResult.CodeNeeded needed -> codeNeeded(needed);
        };
    }

    private ResponseEntity<ApiResponse<CodeNeededResponse>> codeNeeded(SignInResult.CodeNeeded needed) {
        boolean byEmail = needed.method() == TwoStepSignIn.Method.EMAIL;
        boolean sent = byEmail && accountCodes.trySendSignInCode(needed.userId());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.ok(
                new CodeNeededResponse(true, needed.challengeToken(), needed.expiresIn(), needed.method().name()),
                !byEmail ? "Enter the code from your authenticator app."
                        : sent ? "We emailed you a sign-in code." : "The code could not be emailed. Use a recovery code."));
    }

    /** The second step of sign-in: the challenge from /login and a 6-digit code from the app, or a recovery code. Public. */
    @PostMapping("/login/code")
    @SecurityRequirements
    public ResponseEntity<ApiResponse<AuthResponse>> loginCode(@Valid @RequestBody LoginCodeRequest body, HttpServletRequest request) {
        return tokenResponse(HttpStatus.OK, authService.completeSignIn(body.challengeToken(), body.code(), ClientInfo.from(request)), "Signed in.");
    }

    /** Exchange a refresh token for a new pair. Each refresh token works once; reusing an old one signs out the whole session. Public. */
    @PostMapping("/refresh")
    @SecurityRequirements
    public ResponseEntity<ApiResponse<AuthResponse>> refresh(@Valid @RequestBody RefreshTokenRequest body, HttpServletRequest request) {
        return tokenResponse(HttpStatus.OK, authService.refresh(body.refreshToken(), ClientInfo.from(request)), "Session refreshed.");
    }

    /** Revoke a refresh token (sign out this session). Succeeds even if the token is already invalid. Public. */
    @PostMapping("/logout")
    @SecurityRequirements
    public ResponseEntity<ApiResponse<Void>> logout(@Valid @RequestBody RefreshTokenRequest body) {
        authService.logout(body.refreshToken());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.ok("Signed out."));
    }

    private static ResponseEntity<ApiResponse<AuthResponse>> tokenResponse(HttpStatus status, AuthTokens tokens, String message) {
        AuthResponse body = new AuthResponse(tokens.accessToken(), "Bearer", tokens.accessExpiresIn(),
                tokens.refreshToken(), tokens.refreshExpiresIn(), UserResponse.from(tokens.user()));
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(ApiResponse.ok(body, message));
    }
}
