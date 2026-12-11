package com.multivendor.marketplace.auth.user;

import com.multivendor.marketplace.auth.AuthErrorCode;
import com.multivendor.marketplace.auth.authentication.AuthEvents;
import com.multivendor.marketplace.auth.client.OrderStandingClient;
import com.multivendor.marketplace.auth.token.RefreshTokenRepository;
import com.multivendor.marketplace.auth.token.RevocationReason;
import com.multivendor.marketplace.shared.kernel.client.InternalResponses;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.Role;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * A customer closes their own account (Nepal Privacy Act 2075). Refused while they work for a store or the
 * marketplace, or while an order, return or refund is under way. The account is anonymised at once and every
 * session ends; other services forget or anonymise their data on {@code auth.account-deleted}. Orders and tax
 * invoices are kept, as the law requires, but no longer name the person.
 */
@Service
public class AccountDeletion {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder passwordEncoder;
    private final OrderStandingClient orders;
    private final AuthEvents events;
    private final AuditTrail audit;
    private final Clock clock;
    private final TransactionTemplate tx;

    public AccountDeletion(UserRepository users, RefreshTokenRepository refreshTokens, PasswordEncoder passwordEncoder,
                           OrderStandingClient orders, AuthEvents events, AuditTrail audit, Clock clock,
                           PlatformTransactionManager transactionManager) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.passwordEncoder = passwordEncoder;
        this.orders = orders;
        this.events = events;
        this.audit = audit;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    public void deleteOwn(UUID userId, String password) {
        User user = tx.execute(s -> users.findById(userId).orElseThrow(() -> new BusinessException(AuthErrorCode.USER_NOT_FOUND)));
        if (user.isDeleted()) {
            throw new BusinessException(AuthErrorCode.ACCOUNT_DELETED);
        }
        if (!passwordEncoder.matches(password, user.passwordHash())) {
            throw new BusinessException(AuthErrorCode.CURRENT_PASSWORD_INCORRECT);
        }
        if (!Set.of(Role.CUSTOMER).containsAll(user.getRoles())) {
            throw new BusinessException(AuthErrorCode.ACCOUNT_HAS_ROLES);
        }
        // Outside any transaction: a call to another service.
        if (InternalResponses.data(orders.standing(userId)).openOrders() > 0) {
            throw new BusinessException(AuthErrorCode.ACCOUNT_HAS_OPEN_ORDERS);
        }
        String unusable = passwordEncoder.encode(Base64.getEncoder().encodeToString(RANDOM.generateSeed(32)));
        tx.executeWithoutResult(s -> {
            User locked = users.findById(userId).orElseThrow(() -> new BusinessException(AuthErrorCode.USER_NOT_FOUND));
            if (!Set.of(Role.CUSTOMER).containsAll(locked.getRoles())) {
                throw new BusinessException(AuthErrorCode.ACCOUNT_HAS_ROLES);
            }
            Instant now = clock.instant();
            locked.delete(unusable, now);
            refreshTokens.revokeAllForUser(userId, RevocationReason.ACCOUNT_DELETED, now);
            audit.record("ACCOUNT_DELETED", "USER", userId, Map.of());
            events.accountDeleted(userId, now);
        });
    }
}
