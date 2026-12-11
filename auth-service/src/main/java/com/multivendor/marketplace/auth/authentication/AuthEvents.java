package com.multivendor.marketplace.auth.authentication;

import com.multivendor.marketplace.auth.web.ClientInfo;
import com.multivendor.marketplace.shared.persistence.event.OutboxPublisher;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Sign-in activity for device-service (device list and login history). Written to the outbox in the same
 * transaction as the sign-in, so history is complete, and delivered afterwards, so sign-in never waits on it.
 */
@Component
public class AuthEvents {

    public static final String SIGNED_IN = "auth.signed-in";
    public static final String SIGN_IN_FAILED = "auth.sign-in-failed";
    public static final String SESSION_REFRESHED = "auth.session-refreshed";
    public static final String SIGNED_OUT = "auth.signed-out";
    /** For communication-service: warn the account holder (RESET with an emailed code, or CHANGED while signed in). */
    public static final String PASSWORD_CHANGED = "auth.password-changed";
    /** For every service holding a customer's data: forget or anonymise it (the account was closed). */
    public static final String ACCOUNT_DELETED = "auth.account-deleted";

    private final OutboxPublisher outbox;

    public AuthEvents(OutboxPublisher outbox) {
        this.outbox = outbox;
    }

    public void signedIn(UUID userId, UUID sessionId, String method, ClientInfo client) {
        outbox.publish(SIGNED_IN, userId, new SignInActivity(userId, sessionId, method, null, client.deviceId(), client.deviceName(),
                client.platform(), client.appVersion(), client.ipAddress(), client.userAgent()));
    }

    /** @param userId null when the email matches no account; the attempted email is never recorded */
    public void signInFailed(UUID userId, String reason, ClientInfo client) {
        outbox.publish(SIGN_IN_FAILED, userId == null ? "unknown" : userId, new SignInActivity(userId, null, "PASSWORD", reason,
                client.deviceId(), client.deviceName(), client.platform(), client.appVersion(), client.ipAddress(), client.userAgent()));
    }

    public void sessionRefreshed(UUID userId, UUID sessionId, String deviceId, ClientInfo client) {
        outbox.publish(SESSION_REFRESHED, userId, new SignInActivity(userId, sessionId, "REFRESH", null, deviceId, null,
                client.platform(), client.appVersion(), client.ipAddress(), client.userAgent()));
    }

    public void signedOut(UUID userId, UUID sessionId, String deviceId, String reason) {
        outbox.publish(SIGNED_OUT, userId, new SignInActivity(userId, sessionId, null, reason, deviceId, null, null, null, null, null));
    }

    /**
     * @param method  PASSWORD, REGISTRATION or REFRESH
     * @param reason  why a sign-in failed (INVALID_CREDENTIALS, ACCOUNT_LOCKED, ACCOUNT_DISABLED) or a session ended
     */
    public void passwordChanged(UUID userId, String how) {
        outbox.publish(PASSWORD_CHANGED, userId, new PasswordChanged(userId, how));
    }

    public void accountDeleted(UUID userId, java.time.Instant at) {
        outbox.publish(ACCOUNT_DELETED, userId, new AccountDeleted(userId, at));
    }

    public record AccountDeleted(UUID userId, java.time.Instant deletedAt) {
    }

    public record PasswordChanged(UUID userId, String how) {
    }

    public record SignInActivity(UUID userId, UUID sessionId, String method, String reason, String deviceId, String deviceName,
                                 String platform, String appVersion, String ipAddress, String userAgent) {
    }
}
