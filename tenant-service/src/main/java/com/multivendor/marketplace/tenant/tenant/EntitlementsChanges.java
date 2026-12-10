package com.multivendor.marketplace.tenant.tenant;

import com.multivendor.marketplace.shared.persistence.event.OutboxPublisher;
import com.multivendor.marketplace.shared.kernel.tenant.TenantContext;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

/**
 * Every change to what a marketplace may do (plan, override, status) goes through here: the tenant's
 * entitlements version goes up and every service is told, in the same transaction as the change.
 */
@Component
public class EntitlementsChanges {

    public static final String EVENT = "tenant.entitlements-changed";

    private final TenantRepository tenants;
    private final OutboxPublisher outbox;

    public EntitlementsChanges(TenantRepository tenants, OutboxPublisher outbox) {
        this.tenants = tenants;
        this.outbox = outbox;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public long changed(UUID tenantId) {
        Tenant tenant = tenants.lock(tenantId).orElseThrow();
        long version = tenant.nextEntitlementsVersion();
        tenants.flush();
        TenantContext.run(tenantId.toString(), () -> outbox.publish(EVENT, tenantId, Map.of("tenantId", tenantId, "version", version)));
        return version;
    }
}
