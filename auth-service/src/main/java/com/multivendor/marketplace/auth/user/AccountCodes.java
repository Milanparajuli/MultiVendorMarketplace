package com.multivendor.marketplace.auth.user;

import com.multivendor.marketplace.auth.AuthErrorCode;
import com.multivendor.marketplace.auth.authentication.AuthEvents;
import com.multivendor.marketplace.auth.client.CommunicationCodesClient;
import com.multivendor.marketplace.auth.client.CommunicationCodesClient.Issued;
import com.multivendor.marketplace.auth.token.RefreshTokenRepository;
import com.multivendor.marketplace.auth.token.RevocationReason;
import com.multivendor.marketplace.shared.kernel.client.InternalResponses;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Proving an email address and resetting a forgotten password, with codes communication-service emails and checks.
 * Calls to it happen outside any transaction. Its code errors are reported as this service's own codes, and an unknown
 * or disabled account looks exactly like a wrong code, so the answers say nothing about which emails have accounts.
 */
@Service
public class AccountCodes {

    private static final Logger log = LoggerFactory.getLogger(AccountCodes.class);
    private static final Set<String> CODE_ERRORS = Set.of("CODE_INVALID", "CODE_ATTEMPTS_EXCEEDED", "CODE_RECENTLY_SENT", "CODE_SEND_LIMIT");

    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final CommunicationCodesClient codes;
    private final PasswordEncoder passwordEncoder;
    private final AuthEvents events;
    private final AuditTrail audit;
    private final Clock clock;
    private final TransactionTemplate tx;

    public AccountCodes(UserRepository users, RefreshTokenRepository refreshTokens, CommunicationCodesClient codes,
                        PasswordEncoder passwordEncoder, AuthEvents events, AuditTrail audit, Clock clock,
                        PlatformTransactionManager transactionManager) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.codes = codes;
        this.passwordEncoder = passwordEncoder;
        this.events = events;
        this.audit = audit;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /**
     * Emails a reset code if an active account has this address; otherwise does nothing. Either way the caller says the
     * same thing. Limits (one a minute, five an hour) are applied silently for the same reason.
     */
    public void forgotPassword(String email) {
        Optional<User> user = tx.execute(s -> users.findByEmail(Normalizer.email(email)).filter(User::isActive));
        if (user.isEmpty()) {
            return;
        }
        try {
            send("PASSWORD_RESET", user.get());
        } catch (BusinessException e) {
            if (!e.getErrorCode().code().startsWith("CODE_") && !e.getErrorCode().code().equals("MAIL_NOT_CONFIGURED")) {
                throw e;
            }
        }
    }

    /** Sets a new password with the emailed code, signs every device out, and counts as proof of the email address. */
    public void resetPassword(String email, String code, String newPassword) {
        User found = tx.execute(s -> users.findByEmail(Normalizer.email(email)).filter(User::isActive).orElse(null));
        if (found == null) {
            throw new BusinessException(AuthErrorCode.CODE_INVALID);
        }
        verify("PASSWORD_RESET", found.getId(), code);
        String hash = passwordEncoder.encode(newPassword);
        tx.executeWithoutResult(s -> {
            User user = users.findById(found.getId()).orElseThrow(() -> new BusinessException(AuthErrorCode.CODE_INVALID));
            Instant now = clock.instant();
            user.changePassword(hash, now);
            user.markEmailVerified(now);
            refreshTokens.revokeAllForUser(user.getId(), RevocationReason.PASSWORD_RESET, now);
            audit.recordAs(user.getId().toString(), "PASSWORD_RESET", "USER", user.getId(), Map.of());
            events.passwordChanged(user.getId(), "RESET");
        });
    }

    /** Emails a code to the signed-in user's address. */
    public Issued sendVerification(UUID userId) {
        User user = tx.execute(s -> users.findById(userId).orElseThrow(() -> new BusinessException(AuthErrorCode.USER_NOT_FOUND)));
        if (user.isEmailVerified()) {
            throw new BusinessException(AuthErrorCode.EMAIL_ALREADY_VERIFIED);
        }
        return send("EMAIL_VERIFICATION", user);
    }

    /** The code for two-step sign-in by email. One sent in the last minute still works, so that is not an error. */
    public void sendSignInCode(UUID userId) {
        User user = tx.execute(s -> users.findById(userId).orElseThrow(() -> new BusinessException(AuthErrorCode.USER_NOT_FOUND)));
        try {
            send("SIGN_IN", user);
        } catch (BusinessException e) {
            if (e.getErrorCode() != AuthErrorCode.CODE_RECENTLY_SENT) {
                throw e;
            }
        }
    }

    /** At sign-in: a mail problem must not stop someone who has a recovery code. */
    public boolean trySendSignInCode(UUID userId) {
        try {
            sendSignInCode(userId);
            return true;
        } catch (BusinessException e) {
            log.warn("Could not send a sign-in code: {}", e.getMessage());
            return false;
        }
    }

    /** Right after registration: a failure here must not fail the registration; the user can ask again. */
    public void sendVerificationQuietly(UUID userId) {
        try {
            sendVerification(userId);
        } catch (RuntimeException e) {
            log.warn("Could not send the verification code after registration: {}", e.getMessage());
        }
    }

    public User confirmVerification(UUID userId, String code) {
        User user = tx.execute(s -> users.findById(userId).orElseThrow(() -> new BusinessException(AuthErrorCode.USER_NOT_FOUND)));
        if (user.isEmailVerified()) {
            throw new BusinessException(AuthErrorCode.EMAIL_ALREADY_VERIFIED);
        }
        verify("EMAIL_VERIFICATION", userId, code);
        return tx.execute(s -> {
            User current = users.findById(userId).orElseThrow(() -> new BusinessException(AuthErrorCode.USER_NOT_FOUND));
            current.markEmailVerified(clock.instant());
            audit.record("EMAIL_VERIFIED", "USER", userId, Map.of());
            return current;
        });
    }

    private Issued send(String purpose, User user) {
        try {
            return InternalResponses.data(codes.send(new CommunicationCodesClient.SendRequest(purpose, user.getId(), user.getEmail(),
                    user.getFullName())));
        } catch (BusinessException e) {
            throw own(e);
        }
    }

    private void verify(String purpose, UUID userId, String code) {
        try {
            codes.verify(new CommunicationCodesClient.VerifyRequest(purpose, userId, code));
        } catch (BusinessException e) {
            throw own(e);
        }
    }

    /** communication-service's code errors become this service's (documented) codes; anything else passes through. */
    private static BusinessException own(BusinessException e) {
        String code = e.getErrorCode().code();
        return CODE_ERRORS.contains(code) ? new BusinessException(AuthErrorCode.valueOf(code)) : e;
    }
}
