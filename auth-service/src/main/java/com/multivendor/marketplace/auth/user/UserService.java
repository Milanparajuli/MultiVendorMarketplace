package com.multivendor.marketplace.auth.user;

import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.Role;
import com.multivendor.marketplace.auth.AuthErrorCode;
import com.multivendor.marketplace.auth.token.RefreshTokenRepository;
import com.multivendor.marketplace.auth.token.RevocationReason;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Profile, password and role management. */
@Service
@RequiredArgsConstructor
public class UserService {

    /** Roles an administrator may assign. Vendor roles follow vendor membership and are set by the vendor service only. */
    static final Set<Role> ADMIN_ASSIGNABLE = EnumSet.of(Role.CUSTOMER, Role.MODERATOR, Role.FINANCE, Role.ADMIN);
    /** Roles the vendor service may grant or revoke. */
    static final Set<Role> VENDOR_MANAGED = EnumSet.of(Role.VENDOR_OWNER, Role.VENDOR_STAFF);

    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder passwordEncoder;
    private final AuditTrail audit;
    private final Clock clock;
    private final com.multivendor.marketplace.auth.authentication.AuthEvents events;

    @Transactional(readOnly = true)
    public User get(UUID id) {
        return users.findById(id).orElseThrow(() -> new BusinessException(AuthErrorCode.USER_NOT_FOUND));
    }

    @Transactional(readOnly = true)
    public User getByEmail(String email) {
        return users.findByEmail(Normalizer.email(email)).orElseThrow(() -> new BusinessException(AuthErrorCode.USER_NOT_FOUND));
    }

    @Transactional
    public User updateProfile(UUID userId, String fullName, String phone) {
        User user = get(userId);
        String normalizedPhone = Normalizer.phone(phone);
        if (normalizedPhone != null && users.existsByPhoneAndIdNot(normalizedPhone, userId)) {
            throw new BusinessException(AuthErrorCode.PHONE_ALREADY_REGISTERED);
        }
        user.updateProfile(Normalizer.name(fullName), normalizedPhone);
        audit.record("PROFILE_UPDATED", "USER", userId, Map.of());
        return user;
    }

    @Transactional
    public User changeAvatar(UUID userId, String url) {
        User user = get(userId);
        user.changeAvatar(url);
        audit.record("PROFILE_PHOTO_CHANGED", "USER", userId, Map.of());
        return user;
    }

    /** Changes the password and signs the user out everywhere else. */
    @Transactional
    public void changePassword(UUID userId, String currentPassword, String newPassword) {
        User user = get(userId);
        if (!passwordEncoder.matches(currentPassword, user.passwordHash())) {
            throw new BusinessException(AuthErrorCode.CURRENT_PASSWORD_INCORRECT);
        }
        if (passwordEncoder.matches(newPassword, user.passwordHash())) {
            throw new BusinessException(AuthErrorCode.PASSWORD_UNCHANGED);
        }
        Instant now = clock.instant();
        user.changePassword(passwordEncoder.encode(newPassword), now);
        refreshTokens.revokeAllForUser(userId, RevocationReason.PASSWORD_CHANGED, now);
        audit.record("PASSWORD_CHANGED", "USER", userId, Map.of());
        events.passwordChanged(userId, "CHANGED");
    }

    // ---- administration -------------------------------------------------------------------------------

    /** Creates a staff (or customer) account on behalf of an administrator. */
    @Transactional
    public User createByAdmin(UUID adminId, String email, String phone, String fullName, String password, Set<Role> roles) {
        requireAssignable(roles);
        String normalizedEmail = Normalizer.email(email);
        String normalizedPhone = Normalizer.phone(phone);
        if (users.existsByEmail(normalizedEmail)) {
            throw new BusinessException(AuthErrorCode.EMAIL_ALREADY_REGISTERED);
        }
        if (normalizedPhone != null && users.existsByPhone(normalizedPhone)) {
            throw new BusinessException(AuthErrorCode.PHONE_ALREADY_REGISTERED);
        }
        User user = users.save(new User(normalizedEmail, normalizedPhone, Normalizer.name(fullName),
                passwordEncoder.encode(password), roles, clock.instant()));
        audit.record("USER_CREATED_BY_ADMIN", "USER", user.getId(), Map.of("roles", roles.toString()));
        return user;
    }

    @Transactional
    public User changeStatus(UUID adminId, UUID userId, UserStatus status, String reason) {
        forbidSelf(adminId, userId);
        User user = get(userId);
        UserStatus previous = user.getStatus();
        user.changeStatus(status);
        if (status == UserStatus.DISABLED) {
            refreshTokens.revokeAllForUser(userId, RevocationReason.ACCOUNT_DISABLED, clock.instant());
        }
        audit.record("USER_STATUS_CHANGED", "USER", userId, Map.of("from", previous.name(), "to", status.name(), "reason", reason));
        return user;
    }

    /** Replaces the staff roles of a user; vendor roles the user holds are kept as they are. */
    @Transactional
    public User replaceRoles(UUID adminId, UUID userId, Set<Role> requested, String reason) {
        forbidSelf(adminId, userId);
        requireAssignable(requested);
        User user = get(userId);
        Set<Role> before = user.getRoles();
        Set<Role> next = EnumSet.copyOf(requested);
        before.stream().filter(VENDOR_MANAGED::contains).forEach(next::add);
        user.replaceRoles(next);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("from", before.toString());
        details.put("to", next.toString());
        details.put("reason", reason);
        audit.record("USER_ROLES_CHANGED", "USER", userId, details);
        return user;
    }

    // ---- internal (called by other services) ----------------------------------------------------------

    /** Idempotent: granting a role the user already has changes nothing. */
    @Transactional
    public User grantVendorRole(UUID userId, Role role) {
        requireVendorManaged(role);
        User user = get(userId);
        if (user.grantRole(role)) {
            audit.record("ROLE_GRANTED", "USER", userId, Map.of("role", role.name()));
        }
        return user;
    }

    /** Idempotent: revoking a role the user does not have changes nothing. */
    @Transactional
    public User revokeVendorRole(UUID userId, Role role) {
        requireVendorManaged(role);
        User user = get(userId);
        if (user.revokeRole(role)) {
            audit.record("ROLE_REVOKED", "USER", userId, Map.of("role", role.name()));
        }
        return user;
    }

    private static void forbidSelf(UUID adminId, UUID userId) {
        if (adminId.equals(userId)) {
            throw new BusinessException(AuthErrorCode.SELF_MODIFICATION_FORBIDDEN);
        }
    }

    private static void requireAssignable(Set<Role> roles) {
        if (roles.isEmpty() || !ADMIN_ASSIGNABLE.containsAll(roles)) {
            throw new BusinessException(AuthErrorCode.ROLE_NOT_ASSIGNABLE,
                    "Only " + ADMIN_ASSIGNABLE + " can be assigned by an administrator");
        }
    }

    private static void requireVendorManaged(Role role) {
        if (!VENDOR_MANAGED.contains(role)) {
            throw new BusinessException(AuthErrorCode.ROLE_NOT_ASSIGNABLE);
        }
    }
}
