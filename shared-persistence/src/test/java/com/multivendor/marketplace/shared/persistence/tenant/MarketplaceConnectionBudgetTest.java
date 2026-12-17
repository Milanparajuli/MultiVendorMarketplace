package com.multivendor.marketplace.shared.persistence.tenant;

import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Connections to marketplace databases stay within one budget per instance, however many marketplaces are busy
 * (docs/architecture/connection-pooling-context.md): idle connections are handed over, a full budget answers "busy"
 * within the short wait instead of hanging, one marketplace cannot take more than its share, unused pools close.
 */
class MarketplaceConnectionBudgetTest {

    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");
    static final String A = UUID.randomUUID().toString(), B = UUID.randomUUID().toString(), C = UUID.randomUUID().toString();
    static HikariDataSource base;
    static Map<String, MarketplaceRoute> routes;

    @BeforeAll
    static void start() throws Exception {
        postgres.start();
        String server = postgres.getJdbcUrl().replaceFirst("/test(\\?.*)?$", "/");
        base = new HikariDataSource();
        base.setJdbcUrl(postgres.getJdbcUrl());
        base.setUsername(postgres.getUsername());
        base.setPassword(postgres.getPassword());
        try (Connection c = base.getConnection(); Statement st = c.createStatement()) {
            for (String db : List.of("mvm_t_a", "mvm_t_b", "mvm_t_c")) {
                st.execute("create role " + db + "_db login password 'pw'");
                st.execute("create database " + db + " owner " + db + "_db");
            }
        }
        routes = Map.of(A, route(server, "mvm_t_a"), B, route(server, "mvm_t_b"), C, route(server, "mvm_t_c"));
    }

    static MarketplaceRoute route(String server, String db) {
        return new MarketplaceRoute(server + db, db, db + "_db", "pw", 1);
    }

    @AfterAll
    static void stop() {
        base.close();
        postgres.stop();
    }

    static MarketplaceDatabases databases(Duration unusedAfter) {
        var databases = new MarketplaceDatabases(base, "catalog-service",
                new MarketplaceDatabases.Settings(2, 3, 50, Duration.ofSeconds(1), unusedAfter));
        databases.useRoutes(new MarketplaceRoutes() {
            public Optional<MarketplaceRoute> find(String key) {
                return Optional.ofNullable(routes.get(key));
            }

            public Optional<MarketplaceRoute> refresh(String key) {
                return find(key);
            }
        });
        return databases;
    }

    static long serverConnections() throws SQLException {
        try (Connection c = base.getConnection(); Statement st = c.createStatement();
             var rs = st.executeQuery("select count(*) from pg_stat_activity where datname like 'mvm_t_%'")) {
            rs.next();
            return rs.getLong(1);
        }
    }

    @Test
    void idleConnectionsOfAQuietMarketplaceAreHandedToABusyOne() throws Exception {
        try (var databases = databases(Duration.ofMinutes(5))) {
            // A uses its share (2) and C one more: the budget (3) is full, then all go idle.
            List<Connection> held = new ArrayList<>(List.of(databases.connect(A), databases.connect(A), databases.connect(C)));
            for (Connection c : held) {
                c.close();
            }
            assertThat(databases.openConnections()).isEqualTo(3);

            long started = System.nanoTime();
            try (Connection b = databases.connect(B); Statement st = b.createStatement(); var rs = st.executeQuery("select current_database()")) {
                rs.next();
                assertThat(rs.getString(1)).isEqualTo("mvm_t_b");
            }
            assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(1));
            assertThat(databases.openConnections()).isLessThanOrEqualTo(3);
            assertThat(serverConnections()).isLessThanOrEqualTo(3);
        }
    }

    @Test
    void aFullBudgetAnswersBusyQuicklyInsteadOfHanging() throws Exception {
        try (var databases = databases(Duration.ofMinutes(5))) {
            List<Connection> held = List.of(databases.connect(A), databases.connect(A), databases.connect(B));   // all in use
            long started = System.nanoTime();
            assertThatThrownBy(() -> databases.connect(C))
                    .isInstanceOf(SQLException.class)
                    .satisfies(ex -> assertThat(causes(ex)).anyMatch(MarketplaceBusyException.class::isInstance));
            assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(4));
            assertThat(serverConnections()).isLessThanOrEqualTo(3);

            held.get(2).close();                                // one is given back: C gets a connection again
            try (Connection c = databases.connect(C)) {
                assertThat(c.isValid(2)).isTrue();
            }
            for (Connection c : held) {
                c.close();
            }
        }
    }

    @Test
    void oneMarketplaceCannotTakeMoreThanItsShare() throws Exception {
        try (var databases = databases(Duration.ofMinutes(5))) {
            Connection first = databases.connect(A), second = databases.connect(A);
            assertThatThrownBy(() -> databases.connect(A))
                    .satisfies(ex -> assertThat(causes(ex)).anyMatch(MarketplaceBusyException.class::isInstance));
            try (Connection b = databases.connect(B)) {          // another marketplace is not held up
                assertThat(b.isValid(2)).isTrue();
            }
            first.close();
            second.close();
        }
    }

    @Test
    void poolsUnusedForAWhileAreClosed() throws Exception {
        try (var databases = databases(Duration.ofSeconds(2))) {
            databases.connect(A).close();
            databases.connect(B).close();
            assertThat(databases.openPools()).isEqualTo(2);
            long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
            while (databases.openPools() > 0 && System.nanoTime() < deadline) {
                Thread.sleep(200);
            }
            assertThat(databases.openPools()).isZero();
            assertThat(databases.openConnections()).isZero();
            try (Connection a = databases.connect(A)) {          // and opened again on the next request
                assertThat(a.isValid(2)).isTrue();
            }
        }
    }

    static List<Throwable> causes(Throwable ex) {
        List<Throwable> all = new ArrayList<>();
        for (Throwable t = ex; t != null && !all.contains(t); t = t.getCause()) {
            all.add(t);
        }
        return all;
    }
}
