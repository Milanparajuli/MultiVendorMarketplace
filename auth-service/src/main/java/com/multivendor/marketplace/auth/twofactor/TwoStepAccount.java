package com.multivendor.marketplace.auth.twofactor;

import com.multivendor.marketplace.auth.user.AccountCodes;
import com.multivendor.marketplace.shared.kernel.tenant.TenantContext;
import com.multivendor.marketplace.auth.AuthErrorCode;
import com.multivendor.marketplace.auth.user.User;
import com.multivendor.marketplace.auth.user.UserService;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * A user's own two-step settings. Starting, turning off and new recovery codes need the password, so a session left
 * open on someone else's computer cannot change them; turning off and new codes also need a code.
 */
@Service
public class TwoStepAccount {

    private final UserService users;
    private final TwoStepSignIn twoStep;
    private final PasswordEncoder passwords;

    private final AccountCodes codes;

    public TwoStepAccount(UserService users, TwoStepSignIn twoStep, PasswordEncoder passwords, AccountCodes codes) {
        this.codes = codes;
        this.users = users;
        this.twoStep = twoStep;
        this.passwords = passwords;
    }

    public TwoStepSignIn.Status status(UUID userId) {
        return twoStep.status(userId);
    }

    @Transactional
    public TwoStepSignIn.Setup start(UUID userId, String password, String label) {
        User user = checked(userId, password);
        return twoStep.start(userId, user.getEmail(), label);
    }

    /** Emails the first code; {@link #enable} with it turns the email method on. Not for the super-admin. */
    public void startEmail(UUID userId, String password) {
        if (TenantContext.isPlatform()) {
            throw new BusinessException(AuthErrorCode.TWO_STEP_EMAIL_UNAVAILABLE);
        }
        checked(userId, password);
        twoStep.startEmail(userId);
        codes.sendSignInCode(userId);
    }

    /** A code to confirm turning two-step sign-in off, or renewing recovery codes. */
    public void emailCode(UUID userId) {
        if (!twoStep.isOn(userId) || twoStep.status(userId).method() != TwoStepSignIn.Method.EMAIL) {
            throw new BusinessException(AuthErrorCode.TWO_STEP_NOT_ON);
        }
        codes.sendSignInCode(userId);
    }

    @Transactional
    public List<String> enable(UUID userId, String code) {
        users.get(userId);
        return twoStep.enable(userId, code);
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public void disable(UUID userId, String password, String code) {
        checked(userId, password);
        proven(userId, code);
        twoStep.disable(userId, "TWO_STEP_DISABLED");
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public List<String> renewRecoveryCodes(UUID userId, String password, String code) {
        checked(userId, password);
        proven(userId, code);
        return twoStep.renewRecoveryCodes(userId);
    }

    /** An administrator turns it off for someone who lost their phone and recovery codes. */
    @Transactional
    public void reset(UUID userId) {
        users.get(userId);
        if (!twoStep.isOn(userId)) {
            throw new BusinessException(AuthErrorCode.TWO_STEP_NOT_ON);
        }
        twoStep.disable(userId, "TWO_STEP_RESET_BY_ADMIN");
    }

    private User checked(UUID userId, String password) {
        User user = users.get(userId);
        if (user.isDeleted()) {
            throw new BusinessException(AuthErrorCode.ACCOUNT_DELETED);
        }
        if (password == null || !passwords.matches(password, user.passwordHash())) {
            throw new BusinessException(AuthErrorCode.CURRENT_PASSWORD_INCORRECT);
        }
        return user;
    }

    private void proven(UUID userId, String code) {
        if (!twoStep.isOn(userId)) {
            throw new BusinessException(AuthErrorCode.TWO_STEP_NOT_ON);
        }
        if (twoStep.verify(userId, code).isEmpty()) {
            throw new BusinessException(AuthErrorCode.TWO_STEP_CODE_INVALID);
        }
    }
}
