package com.multivendor.marketplace.shared.persistence.tenant;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Liquibase per marketplace schema: repeatable, history inside the schema, one run per schema at a time. */
class SchemaMigratorTest {

    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");
    static PGSimpleDataSource dataSource;

    @BeforeAll
    static void start() {
        postgres.start();
        dataSource = new PGSimpleDataSource();
        dataSource.setUrl(postgres.getJdbcUrl());
        dataSource.setUser(postgres.getUsername());
        dataSource.setPassword(postgres.getPassword());
    }

    @AfterAll
    static void stop() {
        postgres.stop();
    }

    SchemaMigrator migrator() {
        return new SchemaMigrator(List.of(SchemaMigrator.TENANT_CHANGELOG, SchemaMigrator.SHARED_TENANT_CHANGELOG));
    }

    @Test
    void migratesTwoSchemasAndASecondRunChangesNothing() throws Exception {
        SchemaMigrator m = migrator();
        int expected = m.expectedChangeSets();
        assertThat(expected).isEqualTo(2);
        for (String schema : List.of("svc_a", "svc_b")) {
            assertThat(m.migrate(dataSource, schema, Duration.ofSeconds(5))).get().extracting(SchemaMigrator.Outcome::changeSets).isEqualTo(expected);
            assertThat(m.migrate(dataSource, schema, Duration.ofSeconds(5))).get()
                    .satisfies(o -> assertThat(o.changeSets()).isEqualTo(expected))
                    .satisfies(o -> assertThat(o.lastChangeSet()).isEqualTo("shared-tenant-001"));
        }
        assertThat(count("select count(*) from information_schema.tables where table_schema = 'svc_a' and table_name in ('widgets','outbox_events','inbox_events','databasechangelog')")).isEqualTo(4);
        assertThat(count("select count(*) from information_schema.tables where table_schema = 'public' and table_name = 'databasechangelog'")).isZero();
    }

    @Test
    void aSchemaBeingMigratedIsSkippedOrWaitedFor() throws Exception {
        try (Connection holder = dataSource.getConnection(); Statement st = holder.createStatement()) {
            st.execute("select pg_advisory_lock(hashtext(current_database() || '/' || 'svc_locked'))");
            assertThat(migrator().migrate(dataSource, "svc_locked", null)).isEqualTo(Optional.empty());
            assertThatThrownBy(() -> migrator().migrate(dataSource, "svc_locked", Duration.ofMillis(300)))
                    .isInstanceOf(IllegalStateException.class);
            st.execute("select pg_advisory_unlock(hashtext(current_database() || '/' || 'svc_locked'))");
        }
        assertThat(migrator().migrate(dataSource, "svc_locked", null)).isPresent();
    }

    @Test
    void aLiquibaseLockLeftByADeadRunIsCleared() throws Exception {
        migrator().migrate(dataSource, "svc_stale", Duration.ofSeconds(5));
        try (Connection c = dataSource.getConnection(); Statement st = c.createStatement()) {
            st.execute("update svc_stale.databasechangeloglock set locked = true, lockgranted = now(), lockedby = 'dead'");
        }
        assertThat(migrator().migrate(dataSource, "svc_stale", Duration.ofSeconds(5))).isPresent();
    }

    @Test
    void refusesUnsafeSchemaNames() {
        assertThatThrownBy(() -> migrator().migrate(dataSource, "x\"; drop", null)).isInstanceOf(IllegalArgumentException.class);
    }

    private static long count(String sql) throws Exception {
        try (Connection c = dataSource.getConnection(); Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }
}
