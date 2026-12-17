package com.multivendor.marketplace.auth.authentication;

import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.persistence.UuidV7;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.Role;
import com.multivendor.marketplace.auth.AuthErrorCode;
import com.multivendor.marketplace.auth.config.AuthProperties;
import com.multivendor.marketplace.auth.token.RefreshToken;
import com.multivendor.marketplace.auth.token.RefreshTokenRepository;
import com.multivendor.marketplace.auth.token.RefreshTokens;
import com.multivendor.marketplace.auth.token.RevocationReason;
import com.multivendor.marketplace.auth.token.TokenIssuer;
import com.multivendor.marketplace.auth.user.Normalizer;
import com.multivendor.marketplace.auth.user.User;
import com.multivendor.marketplace.auth.user.UserRepository;
import com.multivendor.marketplace.auth.twofactor.TwoStepSignIn;
import com.multivendor.marketplace.auth.web.ClientInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Registration, sign-in, token refresh and sign-out.
 *
 * <p>Sign-in and refresh commit their security bookkeeping (failed-attempt counters, family revocation)
 * even when they reject the request, hence {@code noRollbackFor = BusinessException.class}.
 */
@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    private final UserRepository users;
    private final AuthEvents events;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder passwordEncoder;
    private final TokenIssuer tokenIssuer;
    private final AuthProperties properties;
    private final TwoStepSignIn twoStep;
    private final AuditTrail audit;
    private final Clock clock;
    /** Compared against when the email is unknown, so response time does not reveal which emails exist. */
    private final String dummyHash;

    public AuthService(UserRepository users, RefreshTokenRepository refreshTokens, PasswordEncoder passwordEncoder,
                       TokenIssuer tokenIssuer, AuthProperties properties, AuditTrail audit, Clock clock, AuthEvents events,
                       TwoStepSignIn twoStep) {
        this.twoStep = twoStep;
        this.events = events;
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.passwordEncoder = passwordEncoder;
        this.tokenIssuer = tokenIssuer;
        this.properties = properties;
        this.audit = audit;
        this.clock = clock;
        this.dummyHash = passwordEncoder.encode(RefreshTokens.generate());
    }

    @Transactional
    public AuthTokens register(String email, String phone, String fullName, String password, ClientInfo client) {
        // Platform accounts (super-admins) are never self-created.
        if (com.multivendor.marketplace.shared.kernel.tenant.TenantContext.isPlatform()) {
            throw new com.multivendor.marketplace.shared.kernel.error.BusinessException(com.multivendor.marketplace.shared.kernel.error.CommonErrorCode.FORBIDDEN);
        }
        String normalizedEmail = Normalizer.email(email);
        String normalizedPhone = Normalizer.phone(phone);
        if (users.existsByEmail(normalizedEmail)) {
            throw new BusinessException(AuthErrorCode.EMAIL_ALREADY_REGISTERED);
        }
        if (normalizedPhone != null && users.existsByPhone(normalizedPhone)) {
            throw new BusinessException(AuthErrorCode.PHONE_ALREADY_REGISTERED);
        }
        Instant now = clock.instant();
        User user = users.save(new User(normalizedEmail, normalizedPhone, Normalizer.name(fullName),
                passwordEncoder.encode(password), Set.of(Role.CUSTOMER), now));
        audit.recordAs(user.getId().toString(), "USER_REGISTERED", "USER", user.getId(), Map.of("ip", String.valueOf(client.ipAddress())));
        return startSession(user, client, now, "REGISTRATION");
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public SignInResult login(String email, String password, ClientInfo client) {
        Instant now = clock.instant();
        Optional<User> found = users.findByEmail(Normalizer.email(email));
        if (found.isEmpty()) {
            passwordEncoder.matches(password, dummyHash);
            events.signInFailed(null, "INVALID_CREDENTIALS", client);
            throw new BusinessException(AuthErrorCode.INVALID_CREDENTIALS);
        }
        User user = found.get();
        if (user.isLocked(now)) {
            events.signInFailed(user.getId(), "ACCOUNT_LOCKED", client);
            throw new BusinessException(AuthErrorCode.ACCOUNT_TEMPORARILY_LOCKED);
        }
        if (!passwordEncoder.matches(password, user.passwordHash())) {
            boolean locked = user.recordFailedLogin(properties.maxFailedLogins(), now.plus(properties.lockoutDuration()));
            audit.recordAs(user.getId().toString(), locked ? "LOGIN_LOCKED_OUT" : "LOGIN_FAILED", "USER", user.getId(),
                    Map.of("ip", String.valueOf(client.ipAddress())));
            events.signInFailed(user.getId(), locked ? "ACCOUNT_LOCKED" : "INVALID_CREDENTIALS", client);
            throw new BusinessException(AuthErrorCode.INVALID_CREDENTIALS);
        }
        // Only reveal the account state once the caller has proven they know the password.
        if (!user.isActive()) {
            events.signInFailed(user.getId(), "ACCOUNT_DISABLED", client);
            throw new BusinessException(AuthErrorCode.ACCOUNT_DISABLED);
        }
        if (passwordEncoder.upgradeEncoding(user.passwordHash())) {
            user.upgradePasswordHash(passwordEncoder.encode(password));
        }
        // Two-step sign-in: the password was right, but the session waits for a code. Failed attempts are not
        // cleared yet, so wrong codes keep counting towards the lockout.
        if (twoStep.isOn(user.getId())) {
            audit.recordAs(user.getId().toString(), "LOGIN_CODE_REQUESTED", "USER", user.getId(), Map.of("ip", String.valueOf(client.ipAddress())));
            return new SignInResult.CodeNeeded(twoStep.challenge(user.getId()), TwoStepSignIn.CHALLENGE_TTL.toSeconds(),
                    twoStep.status(user.getId()).method(), user.getId());
        }
        user.recordSuccessfulLogin(now);
        audit.recordAs(user.getId().toString(), "LOGIN_SUCCEEDED", "USER", user.getId(), Map.of("ip", String.valueOf(client.ipAddress())));
        return startSession(user, client, now, "PASSWORD");
    }

    /**
     * The second step: a code from the authenticator app, or a recovery code. Wrong codes count towards the
     * account lockout like wrong passwords, and a challenge allows five tries within five minutes.
     */
    @Transactional(noRollbackFor = BusinessException.class)
    public AuthTokens completeSignIn(String challengeToken, String code, ClientInfo client) {
        Instant now = clock.instant();
        UUID userId = twoStep.openChallenge(challengeToken);
        User user = users.findById(userId).orElseThrow(() -> new BusinessException(AuthErrorCode.TWO_STEP_SIGN_IN_EXPIRED));
        if (user.isLocked(now)) {
            events.signInFailed(user.getId(), "ACCOUNT_LOCKED", client);
            throw new BusinessException(AuthErrorCode.ACCOUNT_TEMPORARILY_LOCKED);
        }
        if (!user.isActive()) {
            events.signInFailed(user.getId(), "ACCOUNT_DISABLED", client);
            throw new BusinessException(AuthErrorCode.ACCOUNT_DISABLED);
        }
        Optional<TwoStepSignIn.Proof> proof = twoStep.verify(user.getId(), code);
        if (proof.isEmpty()) {
            boolean locked = user.recordFailedLogin(properties.maxFailedLogins(), now.plus(properties.lockoutDuration()));
            audit.recordAs(user.getId().toString(), locked ? "LOGIN_LOCKED_OUT" : "LOGIN_CODE_FAILED", "USER", user.getId(),
                    Map.of("ip", String.valueOf(client.ipAddress())));
            events.signInFailed(user.getId(), locked ? "ACCOUNT_LOCKED" : "INVALID_CODE", client);
            throw new BusinessException(locked ? AuthErrorCode.ACCOUNT_TEMPORARILY_LOCKED : AuthErrorCode.TWO_STEP_CODE_INVALID);
        }
        twoStep.closeChallenge(challengeToken);
        user.recordSuccessfulLogin(now);
        audit.recordAs(user.getId().toString(), "LOGIN_SUCCEEDED", "USER", user.getId(),
                Map.of("ip", String.valueOf(client.ipAddress()), "secondStep", proof.get().name()));
        return startSession(user, client, now, proof.get() == TwoStepSignIn.Proof.RECOVERY_CODE ? "RECOVERY_CODE" : "TWO_STEP");
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public AuthTokens refresh(String presentedToken, ClientInfo client) {
        Instant now = clock.instant();
        RefreshToken current = refreshTokens.findByTokenHash(RefreshTokens.hash(presentedToken))
                .orElseThrow(() -> new BusinessException(AuthErrorCode.INVALID_REFRESH_TOKEN));

        if (current.isRevoked()) {
            if (current.getRevokedReason() == RevocationReason.ROTATED) {
                int revoked = refreshTokens.revokeFamily(current.getFamilyId(), RevocationReason.REUSE_DETECTED, now);
                log.warn("Refresh token reuse detected for user {}; revoked {} session token(s)", current.getUserId(), revoked);
                audit.recordAs(current.getUserId().toString(), "REFRESH_TOKEN_REUSE_DETECTED", "USER", current.getUserId(),
                        Map.of("familyId", current.getFamilyId().toString(), "ip", String.valueOf(client.ipAddress())));
            }
            throw new BusinessException(AuthErrorCode.INVALID_REFRESH_TOKEN);
        }
        if (current.isExpired(now)) {
            throw new BusinessException(AuthErrorCode.INVALID_REFRESH_TOKEN);
        }
        User user = users.findById(current.getUserId())
                .orElseThrow(() -> new BusinessException(AuthErrorCode.INVALID_REFRESH_TOKEN));
        if (!user.isActive()) {
            refreshTokens.revokeFamily(current.getFamilyId(), RevocationReason.ACCOUNT_DISABLED, now);
            throw new BusinessException(AuthErrorCode.INVALID_REFRESH_TOKEN);
        }

        String rawToken = RefreshTokens.generate();
        Instant expiresAt = min(now.plus(properties.refreshTokenTtl()), current.getSessionExpiresAt());
        RefreshToken next = refreshTokens.save(new RefreshToken(user.getId(), current.getFamilyId(),
                RefreshTokens.hash(rawToken), expiresAt, current.getSessionExpiresAt(), client.ipAddress(), client.userAgent(),
                current.getDeviceId()));
        current.rotateTo(next.getId(), now);
        // Flush now so that a concurrent refresh with the same token fails on the version check before we answer.
        refreshTokens.flush();
        events.sessionRefreshed(user.getId(), current.getFamilyId(), current.getDeviceId(), client);

        TokenIssuer.IssuedToken access = tokenIssuer.issueUserToken(user);
        return new AuthTokens(access.value(), access.expiresInSeconds(), rawToken, secondsUntil(now, expiresAt), user);
    }

    /** Ends the session the token belongs to. Always succeeds, so it cannot be used to probe tokens. */
    @Transactional
    public void logout(String presentedToken) {
        refreshTokens.findByTokenHash(RefreshTokens.hash(presentedToken)).ifPresent(token -> {
            if (!token.isRevoked()) {
                refreshTokens.revokeFamily(token.getFamilyId(), RevocationReason.LOGOUT, clock.instant());
                audit.recordAs(token.getUserId().toString(), "LOGOUT", "USER", token.getUserId(), Map.of());
                events.signedOut(token.getUserId(), token.getFamilyId(), token.getDeviceId(), "LOGOUT");
            }
        });
    }

    private AuthTokens startSession(User user, ClientInfo client, Instant now, String method) {
        String rawToken = RefreshTokens.generate();
        Instant sessionEnd = now.plus(properties.sessionMaxLifetime());
        Instant expiresAt = min(now.plus(properties.refreshTokenTtl()), sessionEnd);
        UUID familyId = UuidV7.generate();
        refreshTokens.save(new RefreshToken(user.getId(), familyId, RefreshTokens.hash(rawToken), expiresAt, sessionEnd,
                client.ipAddress(), client.userAgent(), client.deviceId()));
        events.signedIn(user.getId(), familyId, method, client);
        TokenIssuer.IssuedToken access = tokenIssuer.issueUserToken(user);
        return new AuthTokens(access.value(), access.expiresInSeconds(), rawToken, secondsUntil(now, expiresAt), user);
    }

    /**
     * Signs out every session opened on one device (from the user's device list in device-service).
     *
     * @return how many session tokens were revoked; 0 when there were none, which is not an error
     */
    @Transactional
    public int signOutDevice(UUID userId, String deviceId) {
        int revoked = refreshTokens.revokeDevice(userId, deviceId, RevocationReason.DEVICE_SIGNED_OUT, clock.instant());
        audit.record("DEVICE_SIGNED_OUT", "USER", userId, Map.of("deviceId", deviceId, "sessions", revoked));
        events.signedOut(userId, null, deviceId, "DEVICE_SIGNED_OUT");
        return revoked;
    }

    private static Instant min(Instant a, Instant b) {
        return a.isBefore(b) ? a : b;
    }

    private static long secondsUntil(Instant now, Instant then) {
        return Math.max(0, then.getEpochSecond() - now.getEpochSecond());
    }
}
