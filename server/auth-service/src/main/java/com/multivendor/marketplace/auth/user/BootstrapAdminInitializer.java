package com.multivendor.marketplace.auth.user;

import com.multivendor.marketplace.common.security.Role;
import com.multivendor.marketplace.auth.config.AuthProperties;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.EnumSet;

/**
 * Creates the first administrator from {@code mvm.auth.bootstrap-admin.*} when no administrator exists.
 * Once an administrator exists it does nothing, so the settings can (and should) be removed afterwards.
 */
@Component
@RequiredArgsConstructor
public class BootstrapAdminInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(BootstrapAdminInitializer.class);

    private final AuthProperties properties;
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        AuthProperties.BootstrapAdmin admin = properties.bootstrapAdmin();
        if (admin == null || isBlank(admin.email()) || isBlank(admin.password())) {
            return;
        }
        if (users.existsWithRole(Role.ADMIN)) {
            return;
        }
        if (!StrongPasswordValidator.isStrong(admin.password())) {
            throw new IllegalStateException("BOOTSTRAP_ADMIN_PASSWORD does not meet the password policy");
        }
        String email = Normalizer.email(admin.email());
        if (users.existsByEmail(email)) {
            throw new IllegalStateException("BOOTSTRAP_ADMIN_EMAIL belongs to an existing non-admin account");
        }
        String name = isBlank(admin.fullName()) ? "Administrator" : Normalizer.name(admin.fullName());
        users.save(new User(email, null, name, passwordEncoder.encode(admin.password()), EnumSet.of(Role.ADMIN), clock.instant()));
        log.info("Created bootstrap administrator {}", email);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
