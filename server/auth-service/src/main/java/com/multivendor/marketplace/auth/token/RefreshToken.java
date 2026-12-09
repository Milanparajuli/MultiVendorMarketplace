package com.multivendor.marketplace.auth.token;

import com.multivendor.marketplace.shared.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * One refresh token. Only its SHA-256 hash is stored. Tokens of one login form a family: each refresh
 * replaces the token with a new one in the same family; presenting a replaced token again means it was
 * stolen, and the whole family is revoked.
 */
@Entity
@Table(name = "refresh_tokens")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RefreshToken extends BaseEntity {

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "family_id", nullable = false, updatable = false)
    private UUID familyId;

    @Column(name = "token_hash", nullable = false, updatable = false, length = 64)
    private String tokenHash;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "session_expires_at", nullable = false, updatable = false)
    private Instant sessionExpiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "revoked_reason", length = 30)
    private RevocationReason revokedReason;

    @Column(name = "replaced_by")
    private UUID replacedBy;

    @Column(name = "created_ip", length = 45, updatable = false)
    private String createdIp;

    @Column(name = "user_agent", length = 255, updatable = false)
    private String userAgent;

    @Column(name = "device_id", length = 64, updatable = false)
    private String deviceId;

    public RefreshToken(UUID userId, UUID familyId, String tokenHash, Instant expiresAt, Instant sessionExpiresAt,
                        String createdIp, String userAgent, String deviceId) {
        this.userId = userId;
        this.familyId = familyId;
        this.tokenHash = tokenHash;
        this.expiresAt = expiresAt;
        this.sessionExpiresAt = sessionExpiresAt;
        this.createdIp = createdIp;
        this.userAgent = userAgent;
        this.deviceId = deviceId;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public boolean isRevoked() {
        return revokedAt != null;
    }

    public boolean isExpired(Instant now) {
        return !expiresAt.isAfter(now) || !sessionExpiresAt.isAfter(now);
    }

    public void revoke(RevocationReason reason, Instant now) {
        if (revokedAt == null) {
            revokedAt = now;
            revokedReason = reason;
        }
    }

    public void rotateTo(UUID successorId, Instant now) {
        revoke(RevocationReason.ROTATED, now);
        replacedBy = successorId;
    }
}
