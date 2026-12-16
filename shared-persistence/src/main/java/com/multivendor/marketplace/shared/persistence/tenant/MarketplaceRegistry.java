package com.multivendor.marketplace.shared.persistence.tenant;

import com.multivendor.marketplace.shared.kernel.tenant.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * The marketplaces this service holds data for ({@code tenant_schemas} in the service's platform schema of {@code mvm_platform}), and
 * their schemas. A marketplace's data lives in its own database ({@link MarketplaceDatabases}), in this service's schema
 * there, created and migrated ({@link SchemaMigrator}: the service's {@code db/changelog/tenant.yaml} plus the shared
 * tables every service keeps per marketplace, outbox, inbox and job state) when tenant-service announces the
 * marketplace. A new version of the service reaches the marketplaces it holds in the background
 * ({@link MarketplaceMigrations}), or on a marketplace's first use if that comes first ({@link #ensureCurrent}); the
 * service starts without waiting for them. Each marketplace's row records how far it is migrated, or why it failed.
 *
 * <p>The marketplace's database is created by tenant-service at onboarding. Only a service whose login is a
 * superuser (tests, single-user setups) creates a missing one itself.
 */
public class MarketplaceRegistry {

    private static final Logger log = LoggerFactory.getLogger(MarketplaceRegistry.class);
    /** How long a request or an event waits for another instance migrating the same marketplace. */
    static final Duration LOCK_WAIT = Duration.ofSeconds(60);
    /** How long a marketplace this service does not hold is not looked up again on use. */
    private static final Duration NOT_HELD_RECHECK = Duration.ofSeconds(30);
    private static final Duration MAX_BACKOFF = Duration.ofHours(1);

    private final MarketplaceDatabases databases;
    private final JdbcClient jdbc;
    private final Clock clock;
    private final SchemaMigrator marketplaceMigrator;
    private final SchemaMigrator platformMigrator;
    /** {@code "order_platform".tenant_schemas}: the list lives in the service's schema of {@code mvm_platform}. */
    private final String table;
    /** Marketplaces known to be migrated to this version: no lookup on their next use. */
    private final Set<String> current = ConcurrentHashMap.newKeySet();
    private final Map<String, Instant> notHeld = new ConcurrentHashMap<>();

    public MarketplaceRegistry(MarketplaceDatabases databases, Clock clock) {
        this.databases = databases;
        this.jdbc = JdbcClient.create(databases.base());
        this.table = "\"" + databases.platformSchema() + "\".tenant_schemas";
        this.clock = clock;
        this.marketplaceMigrator = new SchemaMigrator(List.of(SchemaMigrator.TENANT_CHANGELOG, SchemaMigrator.SHARED_TENANT_CHANGELOG));
        // The super-admin's schema has the service's tables only; its events go through the platform tables.
        this.platformMigrator = new SchemaMigrator(List.of(SchemaMigrator.TENANT_CHANGELOG));
    }

    public MarketplaceDatabases databases() {
        return databases;
    }

    /**
     * Creates (if needed) and migrates the marketplace's schema, then records it. Safe to repeat. Waits for another
     * instance migrating it; throws if the migration fails (the row, if any, records why).
     */
    public void prepare(String tenantKey) {
        String key = TenantContext.normalize(tenantKey);
        if (!TenantContext.PLATFORM.equals(key) && !databases.exists(key)) {
            if (!databases.mayCreate()) {
                throw new IllegalStateException("Marketplace " + key + " has no database yet; tenant-service creates it");
            }
            MarketplaceDatabases.create(databases.base(), key, List.of());
        }
        migrate(key, LOCK_WAIT);
    }

    /**
     * Before a marketplace's connection is used: makes sure its schema is at this version, migrating it now if the
     * background roll-out has not reached it yet. A marketplace this service does not hold is left alone (it is set
     * up by its event or {@link TenantCatchUp}).
     *
     * @throws MarketplaceUpgradingException if it cannot be migrated now (503 for this marketplace only)
     */
    public void ensureCurrent(String tenantKey) {
        if (current.contains(tenantKey)) {
            return;
        }
        Instant now = clock.instant();
        Instant recheck = notHeld.get(tenantKey);
        if (recheck != null && recheck.isAfter(now)) {
            return;
        }
        Optional<Integer> changeSets = jdbc.sql("select changesets from " + table + " where tenant_key = :key")
                .param("key", tenantKey).query(Integer.class).optional();
        if (changeSets.isEmpty()) {
            notHeld.put(tenantKey, now.plus(NOT_HELD_RECHECK));
            return;
        }
        if (changeSets.get() >= expected(tenantKey)) {
            current.add(tenantKey);
            return;
        }
        try {
            migrate(tenantKey, LOCK_WAIT);
        } catch (RuntimeException ex) {
            throw new MarketplaceUpgradingException(tenantKey, ex);
        }
    }

    /**
     * Marketplaces held here whose schema is behind this version and due for an attempt (failed ones back off), oldest
     * first. For the background roll-out.
     */
    public List<String> behind(int limit) {
        return jdbc.sql("""
                        select tenant_key from {table}
                        where tenant_key <> :platform and changesets < :expected
                          and (next_attempt_at is null or next_attempt_at <= :now)
                        order by migrated_at limit :limit
                        """.replace("{table}", table))
                .param("platform", TenantContext.PLATFORM).param("expected", marketplaceMigrator.expectedChangeSets())
                .param("now", Timestamp.from(clock.instant())).param("limit", limit)
                .query(String.class).list();
    }

    /**
     * Migrates a held marketplace unless another instance is doing it right now.
     *
     * @return false when another instance holds it or its database is missing; a failure is recorded, not thrown
     */
    public boolean migrateIfFree(String tenantKey) {
        try {
            return migrate(tenantKey, null);
        } catch (RuntimeException ex) {
            log.warn("Marketplace {}: migration failed; retrying later", tenantKey, ex);
            return false;
        }
    }

    private int expected(String key) {
        return (TenantContext.PLATFORM.equals(key) ? platformMigrator : marketplaceMigrator).expectedChangeSets();
    }

    /** @param wait null: skip if another instance is migrating it */
    private boolean migrate(String key, Duration wait) {
        boolean platform = TenantContext.PLATFORM.equals(key);
        if (!platform && !databases.exists(key)) {
            String why = "No database " + MarketplaceDatabases.databaseOf(key) + " (tenant-service creates it)";
            recordFailure(key, why, false);
            if (wait == null) {
                log.error("Marketplace {}: {}; its requests fail until it exists", key, why);
                return false;
            }
            throw new IllegalStateException(why);
        }
        Optional<SchemaMigrator.Outcome> outcome;
        try {
            outcome = platform
                    ? platformMigrator.migrate(databases.base(), databases.consoleSchema(), wait)
                    : marketplaceMigrator.migrate(databases.direct(key), databases.schema(), wait);
        } catch (RuntimeException ex) {
            recordFailure(key, rootCause(ex), !platform);
            throw ex;
        }
        if (outcome.isEmpty()) {
            return false;
        }
        // schema_name: where the data is (the marketplace's database; the console schema for the super-admin).
        jdbc.sql("""
                        insert into {table} (tenant_key, schema_name, migrated_at, changesets, changelog_version, status, error, attempts, next_attempt_at)
                        values (:key, :where, :now, :changesets, :version, 'READY', null, 0, null)
                        on conflict (tenant_key) do update set schema_name = excluded.schema_name, migrated_at = excluded.migrated_at,
                            changesets = excluded.changesets, changelog_version = excluded.changelog_version, status = 'READY',
                            error = null, attempts = 0, next_attempt_at = null
                        """.replace("{table}", table))
                .param("key", key).param("where", platform ? databases.consoleSchema() : MarketplaceDatabases.databaseOf(key))
                .param("now", Timestamp.from(clock.instant()))
                .param("changesets", outcome.get().changeSets()).param("version", outcome.get().lastChangeSet())
                .update();
        notHeld.remove(key);
        current.add(key);
        return true;
    }

    /**
     * Records why a migration failed, with a backoff for the background roll-out. A marketplace not held yet gets a row
     * too when its database exists (first set-up failed): FAILED with no changesets, so it is retried and visible
     * instead of being forgotten. Without a database there is nothing this service can retry; tenant-service owns that.
     */
    private void recordFailure(String key, String why, boolean addIfMissing) {
        String error = why == null ? "unknown error" : why.length() > 2000 ? why.substring(0, 2000) : why;
        Integer attempts = jdbc.sql("select attempts from " + table + " where tenant_key = :key")
                .param("key", key).query(Integer.class).optional().orElse(null);
        if (attempts == null) {
            if (!addIfMissing) {
                return;
            }
            jdbc.sql("""
                            insert into {table} (tenant_key, schema_name, migrated_at, changesets, changelog_version, status, error, attempts, next_attempt_at)
                            values (:key, :where, :now, 0, null, 'FAILED', :error, 1, :next)
                            on conflict (tenant_key) do nothing
                            """.replace("{table}", table))
                    .param("key", key).param("where", MarketplaceDatabases.databaseOf(key)).param("now", Timestamp.from(clock.instant()))
                    .param("error", error).param("next", Timestamp.from(clock.instant().plus(Duration.ofMinutes(1))))
                    .update();
            current.remove(key);
            return;
        }
        long minutes = Math.min(MAX_BACKOFF.toMinutes(), 1L << Math.min(attempts, 10));
        jdbc.sql("""
                        update {table} set status = 'FAILED', error = :error, attempts = attempts + 1, next_attempt_at = :next
                        where tenant_key = :key
                        """.replace("{table}", table))
                .param("key", key).param("error", error)
                .param("next", Timestamp.from(clock.instant().plus(Duration.ofMinutes(minutes))))
                .update();
        current.remove(key);
    }

    /** The innermost message: "relation \"vendors\" already exists", not the wrapper's "Migration failed". */
    static String rootCause(Throwable ex) {
        Throwable t = ex;
        while (t.getCause() != null && t.getCause() != t) {
            t = t.getCause();
        }
        String message = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
        return t == ex ? message : message + " (" + ex.getClass().getSimpleName() + ")";
    }

    public List<String> tenants() {
        return jdbc.sql("select tenant_key from " + table + " order by tenant_key").query(String.class).list();
    }

    /** The marketplaces (not the platform), for work done in each one's database. */
    public List<String> marketplaces() {
        return tenants().stream().filter(k -> !TenantContext.PLATFORM.equals(k)).toList();
    }

    /**
     * This service finished setting up the marketplace: its {@code tenant.created} is in the marketplace's inbox, which
     * commits together with the schema's initializers. Asked with a direct connection; false if anything is missing.
     */
    public boolean setUpDone(String tenantKey) {
        String key = TenantContext.normalize(tenantKey);
        if (TenantContext.PLATFORM.equals(key) || !databases.exists(key)) {
            return false;
        }
        try (java.sql.Connection c = databases.direct(key).getConnection();
             var st = c.prepareStatement("select exists (select 1 from \"" + databases.schema() + "\".inbox_events where event_type = 'tenant.created')");
             var rs = st.executeQuery()) {
            return rs.next() && rs.getBoolean(1);
        } catch (java.sql.SQLException ex) {
            return false;
        }
    }

    public boolean holds(String tenantKey) {
        return jdbc.sql("select count(*) from " + table + " where tenant_key = :key")
                .param("key", TenantContext.normalize(tenantKey)).query(Long.class).single() > 0;
    }

    /**
     * Runs {@code work} once per marketplace, with that marketplace current (so in its database). One marketplace's
     * failure is logged and does not stop the others. For scheduled jobs.
     */
    public void forEachTenant(Consumer<String> work) {
        for (String key : tenants()) {
            try {
                TenantRoutingDataSource.visiting(() -> TenantContext.run(key, () -> work.accept(key)));
            } catch (RuntimeException ex) {
                log.warn("Job failed for tenant {}; continuing with the others", key, ex);
            }
        }
    }
}
