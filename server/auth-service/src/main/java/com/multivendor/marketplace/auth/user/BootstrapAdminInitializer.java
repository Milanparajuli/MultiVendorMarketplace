package com.multivendor.marketplace.auth.user;

import com.multivendor.marketplace.auth.config.AuthProperties;
import com.multivendor.marketplace.shared.kernel.security.Role;
import com.multivendor.marketplace.shared.kernel.tenant.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.EnumSet;

/**
 * Creates the platform's first super-admin from {@code mvm.auth.bootstrap-admin.*} when none exists. Super-admins
 * live at the platform level (schema {@code platform}), outside every marketplace; they create the marketplaces,
 * and each marketplace gets its own administrator then.
 */
@Component
public class BootstrapAdminInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(BootstrapAdminInitializer.class);

    private final AuthProperties properties;
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;
    private final TransactionTemplate tx;

    public BootstrapAdminInitializer(AuthProperties properties, UserRepository users, PasswordEncoder passwordEncoder, Clock clock,
                                     PlatformTransactionManager transactionManager) {
        this.properties = properties;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    @Override
    public void run(ApplicationArguments args) {
        AuthProperties.BootstrapAdmin admin = properties.bootstrapAdmin();
        if (admin == null || isBlank(admin.email()) || isBlank(admin.password())) {
            return;
        }
        if (!StrongPasswordValidator.isStrong(admin.password())) {
            throw new IllegalStateException("BOOTSTRAP_ADMIN_PASSWORD does not meet the password policy");
        }
        TenantContext.run(TenantContext.PLATFORM, () -> tx.executeWithoutResult(status -> {
            if (users.existsWithRole(Role.SUPER_ADMIN)) {
                return;
            }
            String email = Normalizer.email(admin.email());
            if (users.existsByEmail(email)) {
                throw new IllegalStateException("BOOTSTRAP_ADMIN_EMAIL belongs to an existing platform account");
            }
            String name = isBlank(admin.fullName()) ? "Platform administrator" : Normalizer.name(admin.fullName());
            users.save(new User(email, null, name, passwordEncoder.encode(admin.password()), EnumSet.of(Role.SUPER_ADMIN), clock.instant()));
            log.info("Created platform super-admin {}", email);
        }));
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
