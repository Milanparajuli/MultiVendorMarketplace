package com.multivendor.marketplace.auth.web;

import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import org.springframework.web.bind.annotation.ResponseStatus;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.auth.authentication.AuthService;
import com.multivendor.marketplace.auth.authentication.AuthTokens;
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

    /** Sign in with email and password. Five wrong passwords lock the account for 15 minutes; the gateway also rate-limits this endpoint per IP. Public. */
    @PostMapping("/login")
    @SecurityRequirements
    public ResponseEntity<ApiResponse<AuthResponse>> login(@Valid @RequestBody LoginRequest body, HttpServletRequest request) {
        return tokenResponse(HttpStatus.OK, authService.login(body.email(), body.password(), ClientInfo.from(request)), "Signed in.");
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
