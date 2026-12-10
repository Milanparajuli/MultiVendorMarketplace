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
 * The marketplaces this service holds data for ({@code public.tenant_schemas} in the service's own database), and
 * their schemas. A marketplace's data lives in its own database ({@link TenantDatabases}), in this service's schema
 * there, created and migrated with the service's {@code db/migration/tenant} scripts plus the shared tables every
 * service keeps per marketplace ({@code db/shared/tenant}: outbox, inbox, job state), when tenant-service announces
 * the marketplace; and migrated again at every start, so a new version reaches every marketplace.
 *
 * <p>The marketplace's database is created by tenant-service at onboarding. Only a service whose login is a
 * superuser (tests, single-user setups) creates a missing one itself.
 */
public class TenantSchemas {

    private static final Logger log = LoggerFactory.getLogger(TenantSchemas.class);
    public static final String TENANT_LOCATION = "classpath:db/migration/tenant";
    public static final String SHARED_TENANT_LOCATION = "classpath:db/shared/tenant";
    static final String SHARED_HISTORY = "flyway_shared_history";

    private final TenantDatabases databases;
    private final JdbcClient jdbc;
    private final Clock clock;

    public TenantSchemas(TenantDatabases databases, Clock clock) {
        this.databases = databases;
        this.jdbc = JdbcClient.create(databases.base());
        this.clock = clock;
    }

    public TenantDatabases databases() {
        return databases;
    }

    /** Creates (if needed) and migrates the marketplace's schema, then records it. Safe to repeat. */
    public void prepare(String tenantKey) {
        String key = TenantContext.normalize(tenantKey);
        String where;
        if (TenantContext.PLATFORM.equals(key)) {
            jdbc.sql("create schema if not exists \"" + TenantContext.PLATFORM + "\"").update();
            migrate(databases.base(), TenantContext.PLATFORM, false);
            where = TenantContext.PLATFORM;
        } else {
            if (!databases.exists(key)) {
                if (!databases.mayCreate()) {
                    throw new IllegalStateException("Marketplace " + key + " has no database yet; tenant-service creates it");
                }
                TenantDatabases.create(databases.base(), key, List.of());
            }
            migrate(databases.direct(key), databases.schema(), true);
            where = TenantDatabases.databaseOf(key);
        }
        // schema_name: where the marketplace's data is (its database; "platform" for the super-admin's schema).
        jdbc.sql("""
                        insert into public.tenant_schemas (tenant_key, schema_name, migrated_at)
                        values (:key, :where, :now)
                        on conflict (tenant_key) do update set schema_name = excluded.schema_name, migrated_at = excluded.migrated_at
                        """)
                .param("key", key).param("where", where).param("now", Timestamp.from(clock.instant()))
                .update();
    }

    /**
     * Migrates every known marketplace; run at start-up. A marketplace whose database is missing (not moved yet,
     * see scripts/move-tenants-to-own-databases.sh) is reported and skipped, so the others still start.
     */
    public void migrateAll() {
        for (String key : tenants()) {
            if (TenantContext.PLATFORM.equals(key)) {
                migrate(databases.base(), TenantContext.PLATFORM, false);
            } else if (databases.exists(key)) {
                migrate(databases.direct(key), databases.schema(), true);
            } else {
                log.error("Marketplace {} has no database {}; its requests will fail until it is created", key, TenantDatabases.databaseOf(key));
            }
        }
    }

    public List<String> tenants() {
        return jdbc.sql("select tenant_key from public.tenant_schemas order by tenant_key").query(String.class).list();
    }

    /** The marketplaces (not the platform), for work done in each one's database. */
    public List<String> marketplaces() {
        return tenants().stream().filter(k -> !TenantContext.PLATFORM.equals(k)).toList();
    }

    public boolean holds(String tenantKey) {
        return jdbc.sql("select count(*) from public.tenant_schemas where tenant_key = :key")
                .param("key", TenantContext.normalize(tenantKey)).query(Long.class).single() > 0;
    }

    /**
     * Runs {@code work} once per marketplace, with that marketplace current (so in its database). One marketplace's
     * failure is logged and does not stop the others. For scheduled jobs.
     */
    public void forEachTenant(Consumer<String> work) {
        for (String key : tenants()) {
            try {
                TenantSchemaDataSource.visiting(() -> TenantContext.run(key, () -> work.accept(key)));
            } catch (RuntimeException ex) {
                log.warn("Job failed for tenant {}; continuing with the others", key, ex);
            }
        }
    }

    private static void migrate(DataSource dataSource, String schema, boolean withSharedTables) {
        Flyway.configure()
                .dataSource(dataSource)
                .schemas(schema)
                .defaultSchema(schema)
                .createSchemas(true)
                .locations(TENANT_LOCATION)
                .load()
                .migrate();
        if (withSharedTables) {
            Flyway.configure()
                    .dataSource(dataSource)
                    .schemas(schema)
                    .defaultSchema(schema)
                    .table(SHARED_HISTORY)
                    .baselineOnMigrate(true)
                    .baselineVersion("0")
                    .locations(SHARED_TENANT_LOCATION)
                    .load()
                    .migrate();
        }
    }
}
