package com.multivendor.marketplace.auth.user;

import com.multivendor.marketplace.shared.persistence.BaseEntity;
import com.multivendor.marketplace.shared.kernel.security.Role;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;

@Entity
@Table(name = "users")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class User extends BaseEntity {

    @Column(name = "email", nullable = false, length = 254)
    private String email;

    @Column(name = "phone", length = 16)
    private String phone;

    @Column(name = "full_name", nullable = false, length = 120)
    private String fullName;

    @Getter(AccessLevel.NONE)
    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private UserStatus status;

    @Column(name = "failed_login_attempts", nullable = false)
    private int failedLoginAttempts;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    @Column(name = "password_changed_at", nullable = false)
    private Instant passwordChangedAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    /** A path under the marketplace's media endpoint, or null. */
    @Column(name = "avatar_url", length = 300)
    private String avatarUrl;

    public void changeAvatar(String url) {
        this.avatarUrl = url;
    }

    @Column(name = "email_verified_at")
    private Instant emailVerifiedAt;

    @Getter(AccessLevel.NONE)
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "user_roles", joinColumns = @JoinColumn(name = "user_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 30)
    private Set<Role> roles = new HashSet<>();

    public User(String email, String phone, String fullName, String passwordHash, Set<Role> roles, Instant now) {
        this.email = email;
        this.phone = phone;
        this.fullName = fullName;
        this.passwordHash = passwordHash;
        this.status = UserStatus.ACTIVE;
        this.passwordChangedAt = now;
        this.roles.addAll(roles);
    }

    public String passwordHash() {
        return passwordHash;
    }

    public Set<Role> getRoles() {
        return roles.isEmpty() ? Collections.emptySet() : Collections.unmodifiableSet(EnumSet.copyOf(roles));
    }

    public boolean isActive() {
        return status == UserStatus.ACTIVE;
    }

    public boolean isLocked(Instant now) {
        return lockedUntil != null && lockedUntil.isAfter(now);
    }

    /** Counts a wrong password; locks the account once the limit is reached. Returns true if it is now locked. */
    public boolean recordFailedLogin(int maxAttempts, Instant lockUntil) {
        failedLoginAttempts++;
        if (failedLoginAttempts >= maxAttempts) {
            failedLoginAttempts = 0;
            lockedUntil = lockUntil;
            return true;
        }
        return false;
    }

    public void recordSuccessfulLogin(Instant now) {
        failedLoginAttempts = 0;
        lockedUntil = null;
        lastLoginAt = now;
    }

    public void changePassword(String newHash, Instant now) {
        passwordHash = newHash;
        passwordChangedAt = now;
        failedLoginAttempts = 0;
        lockedUntil = null;
    }

    public boolean isEmailVerified() {
        return emailVerifiedAt != null;
    }

    /** A code sent to the address was entered. Verifying again keeps the first time. */
    public void markEmailVerified(Instant now) {
        if (emailVerifiedAt == null) {
            emailVerifiedAt = now;
        }
    }

    /** Re-hashes with the current algorithm after a successful login when the stored hash is outdated. */
    public void upgradePasswordHash(String newHash) {
        passwordHash = newHash;
    }

    public void updateProfile(String fullName, String phone) {
        this.fullName = fullName;
        this.phone = phone;
    }

    /**
     * Closes the account for good: who it was is erased (the email becomes an unusable placeholder so the address
     * can register again), every role is removed and the password can never match.
     */
    public void delete(String unusablePasswordHash, Instant now) {
        this.email = "deleted-" + getId() + "@deleted.invalid";
        this.fullName = "Deleted customer";
        this.phone = null;
        this.passwordHash = unusablePasswordHash;
        this.roles.clear();
        this.status = UserStatus.DELETED;
        this.deletedAt = now;
        this.emailVerifiedAt = null;
        this.avatarUrl = null;
    }

    public boolean isDeleted() {
        return status == UserStatus.DELETED;
    }

    public void changeStatus(UserStatus newStatus) {
        if (status == UserStatus.DELETED) {
            throw new com.multivendor.marketplace.shared.kernel.error.BusinessException(
                    com.multivendor.marketplace.auth.AuthErrorCode.ACCOUNT_DELETED);
        }
        status = newStatus;
        if (newStatus == UserStatus.ACTIVE) {
            failedLoginAttempts = 0;
            lockedUntil = null;
        }
    }

    public void replaceRoles(Set<Role> newRoles) {
        roles.clear();
        roles.addAll(newRoles);
    }

    public boolean grantRole(Role role) {
        return roles.add(role);
    }

    public boolean revokeRole(Role role) {
        return roles.remove(role);
    }
}
