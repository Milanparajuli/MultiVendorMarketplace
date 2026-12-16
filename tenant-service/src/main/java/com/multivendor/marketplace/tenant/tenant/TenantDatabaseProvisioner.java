package com.multivendor.marketplace.tenant.tenant;

import com.multivendor.marketplace.shared.persistence.tenant.MarketplaceDatabases;
import com.zaxxer.hikari.HikariDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.util.List;
import java.util.UUID;

/**
 * Gives every marketplace its own database ({@code mvm_t_<id>}), which only the services' own logins may open, each
 * in its own schema there. This service's login needs the right to create databases (CREATEDB), and nothing more.
 *
 * <p>A new marketplace's database is created right after the marketplace is saved (never inside the transaction:
 * PostgreSQL cannot create a database in one). Services that receive {@code tenant.created} before it exists fail
 * the delivery and get it again seconds later. Every minute, marketplaces still being set up are checked again,
 * and at start-up every open marketplace is, so a marketplace from before this existed gets its database too.
 */
@Component
public class TenantDatabaseProvisioner {

    private static final Logger log = LoggerFactory.getLogger(TenantDatabaseProvisioner.class);

    private final HikariDataSource admin;
    private final JdbcClient jdbc;
    private final List<String> logins;

    public TenantDatabaseProvisioner(DataSource dataSource, JdbcClient jdbc,
                                     @Value("${mvm.tenant.database-logins}") List<String> logins) {
        if (!(dataSource instanceof HikariDataSource hikari)) {
            throw new IllegalStateException("Creating marketplace databases needs the Hikari pool");
        }
        this.admin = hikari;
        this.jdbc = jdbc;
        this.logins = List.copyOf(logins);
    }

    /** Creates the marketplace's database if missing and (re)grants the services' logins. Safe to repeat. */
    public void provision(UUID tenantId) {
        MarketplaceDatabases.create(admin, tenantId.toString(), logins);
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
        ids("select id from tenants where status = 'PROVISIONING'").forEach(this::provisionQuietly);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void provisionOpen() {
        ids("select id from tenants where status <> 'TERMINATED'").forEach(this::provisionQuietly);
    }

    private List<UUID> ids(String sql) {
        return jdbc.sql(sql).query(UUID.class).list();
    }
}
