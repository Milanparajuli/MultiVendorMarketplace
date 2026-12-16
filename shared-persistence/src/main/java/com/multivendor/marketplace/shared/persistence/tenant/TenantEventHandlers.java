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
            // Ready only once the set-up is saved: reporting it earlier could open the marketplace with this service's
            // work rolled back. If this report is lost, TenantCatchUp sends it again (it checks the inbox row).
            Runnable report = () -> {
                try {
                    directory.ready(tenantId, serviceName);
                } catch (RuntimeException ex) {
                    org.slf4j.LoggerFactory.getLogger(TenantEventHandlers.class)
                            .warn("{}: could not report marketplace {} ready; the catch-up will report it", serviceName, tenantId, ex);
                }
            };
            if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
                org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                        new org.springframework.transaction.support.TransactionSynchronization() {
                            @Override
                            public void afterCommit() {
                                report.run();
                            }
                        });
            } else {
                directory.ready(tenantId, serviceName);
            }
        });
    }

    /** A plan, override or status changed: drop the cached entitlements older than the announced version. */
    public static EventHandler entitlementsChanged(TenantEntitlements entitlements) {
        return handler("tenant.entitlements-changed", event -> entitlements.changed(
                UUID.fromString(event.payload().get("tenantId").asString()), event.payload().get("version").asLong()));
    }

    /**
     * The marketplace's database password was changed: fetch it now, so new connections use it. Connections already open
     * keep working, and a connection refused before this arrives fetches it too ({@link MarketplaceDatabases#connect}).
     */
    public static EventHandler databasePasswordChanged(MarketplaceDatabases databases) {
        return handler("tenant.database-password-changed", event ->
                databases.passwordChanged(event.payload().get("tenantId").asString()));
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
