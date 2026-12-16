package com.multivendor.marketplace.shared.persistence.tenant;

import com.multivendor.marketplace.shared.persistence.event.EventHandler;
import com.multivendor.marketplace.shared.kernel.event.EventEnvelope;
import com.multivendor.marketplace.shared.kernel.tenant.TenantDirectoryClient;
import com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements;

import java.util.UUID;

/** The events every tenant-aware service receives from tenant-service. */
public final class TenantEventHandlers {

    public static final String SOURCE = "tenant-service";

    private TenantEventHandlers() {
    }

    /** A new marketplace: prepare its schema, then report ready. Repeats are harmless. */
    public static EventHandler tenantCreated(MarketplaceRegistry schemas, TenantDirectoryClient directory, String serviceName,
                                             java.util.List<TenantInitializer> initializers) {
        return handler("tenant.created", event -> {
            UUID tenantId = UUID.fromString(event.payload().get("tenantId").asString());
            schemas.prepare(tenantId.toString());
            com.multivendor.marketplace.shared.kernel.tenant.TenantContext.run(tenantId.toString(),
                    () -> initializers.forEach(i -> i.initialize(tenantId, event.payload())));
            // The reply carries no data; an error status already raises an exception.
            directory.ready(tenantId, serviceName);
        });
    }

    /** A plan, override or status changed: drop the cached entitlements older than the announced version. */
    public static EventHandler entitlementsChanged(TenantEntitlements entitlements) {
        return handler("tenant.entitlements-changed", event -> entitlements.changed(
                UUID.fromString(event.payload().get("tenantId").asString()), event.payload().get("version").asLong()));
    }

    private static EventHandler handler(String type, java.util.function.Consumer<EventEnvelope> action) {
        return new EventHandler() {
            @Override
            public String eventType() {
                return type;
            }

            @Override
            public String source() {
                return SOURCE;
            }

            @Override
            public void handle(EventEnvelope event) {
                action.accept(event);
            }
        };
    }
}
