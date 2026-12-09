package com.multivendor.marketplace.shared.persistence.tenant;

import com.multivendor.marketplace.shared.kernel.tenant.TenantContext;
import org.flywaydb.core.Flyway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;

import javax.sql.DataSource;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.List;
import java.util.function.Consumer;

/**
 * The tenants this service holds data for ({@code public.tenant_schemas}), and their schemas. A tenant's schema
 * is created and migrated with the service's {@code db/migration/tenant} scripts when tenant-service announces
 * the tenant, and migrated again at every start, so a new version reaches every tenant.
 */
public class TenantSchemas {

    private static final Logger log = LoggerFactory.getLogger(TenantSchemas.class);
    public static final String TENANT_LOCATION = "classpath:db/migration/tenant";

    private final DataSource rawDataSource;
    private final JdbcClient jdbc;
    private final Clock clock;

    /** @param rawDataSource the pool itself, not the tenant-routing wrapper */
    public TenantSchemas(DataSource rawDataSource, Clock clock) {
        this.rawDataSource = rawDataSource;
        this.jdbc = JdbcClient.create(rawDataSource);
        this.clock = clock;
    }

    /** Creates (if needed) and migrates the tenant's schema, then records it. Safe to repeat. */
    public void prepare(String tenantKey) {
        String key = TenantContext.normalize(tenantKey);
        String schema = TenantContext.schemaOf(key);
        jdbc.sql("create schema if not exists \"" + schema + "\"").update();
        migrate(schema);
        jdbc.sql("""
                        insert into public.tenant_schemas (tenant_key, schema_name, migrated_at)
                        values (:key, :schema, :now)
                        on conflict (tenant_key) do update set migrated_at = excluded.migrated_at
                        """)
                .param("key", key).param("schema", schema).param("now", Timestamp.from(clock.instant()))
                .update();
    }

    /** Migrates every known tenant schema; run at start-up. */
    public void migrateAll() {
        for (String key : tenants()) {
            migrate(TenantContext.schemaOf(key));
        }
    }

    public List<String> tenants() {
        return jdbc.sql("select tenant_key from public.tenant_schemas order by tenant_key").query(String.class).list();
    }

    public boolean holds(String tenantKey) {
        return jdbc.sql("select count(*) from public.tenant_schemas where tenant_key = :key")
                .param("key", TenantContext.normalize(tenantKey)).query(Long.class).single() > 0;
    }

    /**
     * Runs {@code work} once per tenant, with that tenant current. One tenant's failure is logged and does not
     * stop the others. For scheduled jobs.
     */
    public void forEachTenant(Consumer<String> work) {
        for (String key : tenants()) {
            try {
                TenantContext.run(key, () -> work.accept(key));
            } catch (RuntimeException ex) {
                log.warn("Job failed for tenant {}; continuing with the others", key, ex);
            }
        }
    }

    private void migrate(String schema) {
        Flyway.configure()
                .dataSource(rawDataSource)
                .schemas(schema)
                .defaultSchema(schema)
                .createSchemas(true)
                .locations(TENANT_LOCATION)
                .load()
                .migrate();
    }
}
