package com.multivendor.marketplace.tenant.tenant;

import com.multivendor.marketplace.tenant.database.MarketplaceDatabaseService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Creates every marketplace's database ({@code mvm_t_<slug>}) and its one login, with the root database login
 * ({@link MarketplaceDatabaseService}). The route (name, login, sealed password) is recorded when the marketplace is
 * created; the database itself right after the commit (never inside the transaction: PostgreSQL cannot create a
 * database in one). Services that ask for the route before it exists are told it is not ready and try again. Every
 * minute, marketplaces still being set up are checked again, and at start-up every open one is, so each login always
 * has the stored password.
 */
@Component
public class TenantDatabaseProvisioner {

    private static final Logger log = LoggerFactory.getLogger(TenantDatabaseProvisioner.class);

    private final MarketplaceDatabaseService databases;
    private final JdbcClient jdbc;

    public TenantDatabaseProvisioner(MarketplaceDatabaseService databases, JdbcClient jdbc) {
        this.databases = databases;
        this.jdbc = jdbc;
    }

    /** Creates the marketplace's login and database if missing. Safe to repeat. */
    public void provision(UUID tenantId) {
        databases.provision(tenantId);
    }

    /** Never fails the caller: a failure is logged, and the minute check tries again. */
    public void provisionQuietly(UUID tenantId) {
        try {
            provision(tenantId);
        } catch (RuntimeException ex) {
            log.warn("Could not create the database of marketplace {}; trying again within a minute", tenantId, ex);
        }
    }

    @Scheduled(fixedDelayString = "${mvm.tenant.database-check-every:PT1M}", initialDelayString = "${mvm.tenant.database-check-every:PT1M}")
    public void provisionPending() {
        ids("select t.id from tenants t join tenant_database_routes r on r.tenant_id = t.id where t.status = 'PROVISIONING'").forEach(this::provisionQuietly);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void provisionOpen() {
        ids("select t.id from tenants t join tenant_database_routes r on r.tenant_id = t.id where t.status <> 'TERMINATED'").forEach(this::provisionQuietly);
    }

    private List<UUID> ids(String sql) {
        return jdbc.sql(sql).query(UUID.class).list();
    }
}
