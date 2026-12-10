package com.multivendor.marketplace.auth.user;

import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.persistence.tenant.TenantInitializer;
import com.multivendor.marketplace.shared.kernel.security.Role;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.time.Clock;
import java.util.EnumSet;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * A new marketplace's first administrator, chosen by the super-admin. tenant-service sends only a BCrypt hash
 * of the password; anything else (in particular a plain-text "{noop}" value) is refused.
 */
@Component
public class FirstAdminInitializer implements TenantInitializer {

    private static final Logger log = LoggerFactory.getLogger(FirstAdminInitializer.class);
    private static final Pattern BCRYPT = Pattern.compile("^\\{bcrypt}\\$2[aby]?\\$\\d{2}\\$[./A-Za-z0-9]{53}$");

    private final UserRepository users;
    private final AuditTrail audit;
    private final Clock clock;

    public FirstAdminInitializer(UserRepository users, AuditTrail audit, Clock clock) {
        this.users = users;
        this.audit = audit;
        this.clock = clock;
    }

    @Override
    public void initialize(UUID tenantId, JsonNode payload) {
        JsonNode admin = payload.get("admin");
        if (admin == null || admin.isNull()) {
            return;
        }
        String email = Normalizer.email(admin.get("email").asString());
        if (users.existsByEmail(email)) {
            return;    // already created by an earlier delivery of this event
        }
        String hash = admin.get("passwordHash").asString();
        if (!BCRYPT.matcher(hash).matches()) {
            throw new IllegalArgumentException("The first administrator's password must arrive as a BCrypt hash");
        }
        User user = users.save(new User(email, Normalizer.phone(admin.get("phone").asString()), Normalizer.name(admin.get("fullName").asString()), hash,
                EnumSet.of(Role.ADMIN, Role.CUSTOMER), clock.instant()));
        audit.recordAs("tenant-service", "USER_CREATED", "USER", user.getId(), Map.of("roles", "ADMIN", "reason", "Marketplace created"));
        log.info("Created the first administrator of marketplace {}", tenantId);
    }
}
