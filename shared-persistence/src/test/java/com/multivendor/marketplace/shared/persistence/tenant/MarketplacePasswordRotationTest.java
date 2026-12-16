package com.multivendor.marketplace.shared.persistence.tenant;

import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** A service keeps working while its marketplace's database password is changed (target-architecture.md section 6). */
class MarketplacePasswordRotationTest {

    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    static final String KEY = UUID.randomUUID().toString();
    static HikariDataSource base;
    static String server;

    @BeforeAll
    static void start() throws Exception {
        postgres.start();
        server = postgres.getJdbcUrl().replaceFirst("/test(\\?.*)?$", "/");
        base = new HikariDataSource();
        base.setJdbcUrl(postgres.getJdbcUrl());
        base.setUsername(postgres.getUsername());
        base.setPassword(postgres.getPassword());
        try (Connection c = base.getConnection(); Statement st = c.createStatement()) {
            st.execute("create role shop_db login password 'password-1'");
            st.execute("create database mvm_t_shop owner shop_db");
        }
    }

    @AfterAll
    static void stop() {
        base.close();
        postgres.stop();
    }

    /** tenant-service as seen by a service: {@link #find} may give a stale copy, {@link #refresh} the current route. */
    static final class Routes implements MarketplaceRoutes {
        volatile MarketplaceRoute current = route("password-1", 1);
        volatile MarketplaceRoute copy = current;
        final AtomicInteger refreshes = new AtomicInteger();

        @Override
        public Optional<MarketplaceRoute> find(String tenantKey) {
            return Optional.of(copy);
        }

        @Override
        public Optional<MarketplaceRoute> refresh(String tenantKey) {
            refreshes.incrementAndGet();
            copy = current;
            return Optional.of(copy);
        }

        void change(String password, int version) throws Exception {
            try (Connection c = base.getConnection(); Statement st = c.createStatement()) {
                st.execute("alter role shop_db password '" + password + "'");
            }
            current = route(password, version);
        }

        static MarketplaceRoute route(String password, int version) {
            return new MarketplaceRoute(server + "mvm_t_shop", "mvm_t_shop", "shop_db", password, version);
        }
    }

    @Test
    void requestsKeepWorkingWhileThePasswordChanges() throws Exception {
        Routes routes = new Routes();
        try (MarketplaceDatabases databases = new MarketplaceDatabases(base, "catalog-service", 3)) {
            databases.useRoutes(routes);
            Connection held = databases.connect(KEY);           // a request in flight across the change

            // Changed, and this service has not heard yet: its next new connection is refused once, it fetches the
            // current password and retries, and the request succeeds.
            routes.change("password-2", 2);
            databases.release(KEY);                               // no idle connection to reuse: a new one must sign in
            for (int i = 0; i < 20; i++) {
                try (Connection c = databases.connect(KEY); Statement st = c.createStatement(); var rs = st.executeQuery("select 1")) {
                    assertThat(rs.next()).isTrue();
                }
                databases.release(KEY);
            }
            assertThat(routes.refreshes.get()).isEqualTo(1);
            try (Statement st = held.createStatement(); var rs = st.executeQuery("select current_user")) {
                assertThat(rs.next() && "shop_db".equals(rs.getString(1))).isTrue();
            }
            held.close();

            // Changed again, and this time the announcement arrives first: no refused sign-in at all.
            routes.change("password-3", 3);
            databases.passwordChanged(KEY);
            databases.release(KEY);
            try (Connection c = databases.connect(KEY)) {
                assertThat(c.isValid(2)).isTrue();
            }
            assertThat(routes.refreshes.get()).isEqualTo(2);
            // Changed again, not announced, while many requests need new connections at once (the live failure):
            // they share one fetch and get connections in well under the pool's connection timeout.
            Thread.sleep(RouteConnector.MIN_FETCH_GAP.toMillis() + 100);
            routes.change("password-4", 4);
            databases.release(KEY);
            var pool = java.util.concurrent.Executors.newFixedThreadPool(8);
            long started = System.nanoTime();
            List<java.util.concurrent.Future<Boolean>> results = new java.util.ArrayList<>();
            for (int i = 0; i < 8; i++) {
                results.add(pool.submit(() -> {
                    try (Connection c = databases.connect(KEY); Statement st = c.createStatement(); var rs = st.executeQuery("select pg_sleep(0.2), 1")) {
                        return rs.next();
                    }
                }));
            }
            for (var result : results) {
                assertThat(result.get(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            }
            pool.shutdown();
            assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(5));
            assertThat(routes.refreshes.get()).isEqualTo(3);

            // The old passwords no longer open anything.
            org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                    DriverManager.getConnection(server + "mvm_t_shop", "shop_db", "password-2").close());
        }
    }
}
