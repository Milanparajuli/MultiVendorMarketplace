package com.multivendor.marketplace.shared.persistence.tenant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.datasource.AbstractDataSource;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Optional;
import java.util.Properties;
import java.util.function.Function;

/**
 * Opens one marketplace's connections for its Hikari pool, with the route's current login and password.
 *
 * <p>When PostgreSQL refuses the password (tenant-service changed it, and this instance has not heard yet), it fetches
 * the route once and signs in again with the new password, inside the pool's own connection set-up. So requests
 * waiting for a connection get one as soon as that is done, instead of waiting out the pool's whole connection
 * timeout. Threads that hit the refusal together share one fetch, and a password that stays wrong is fetched at most
 * once per {@link #MIN_FETCH_GAP}. Connections already open are unaffected: PostgreSQL keeps signed-in sessions.
 */
final class RouteConnector extends AbstractDataSource {

    private static final Logger log = LoggerFactory.getLogger(RouteConnector.class);
    static final Duration MIN_FETCH_GAP = Duration.ofSeconds(1);

    /** Seconds before a connection that stopped answering (a dead network) is given up; above any statement timeout. */
    static final int SOCKET_TIMEOUT_SECONDS = 120;
    static final int CONNECT_TIMEOUT_SECONDS = 5;

    private final String tenantKey;
    private final Function<String, Optional<MarketplaceRoute>> fetch;
    private final ConnectionBudget budget;
    private volatile MarketplaceRoute route;
    private volatile int loginTimeoutSeconds;
    private long lastFetchNanos;

    RouteConnector(String tenantKey, MarketplaceRoute route, Function<String, Optional<MarketplaceRoute>> fetch, ConnectionBudget budget) {
        this.tenantKey = tenantKey;
        this.route = route;
        this.fetch = fetch;
        this.budget = budget;
        this.lastFetchNanos = System.nanoTime() - MIN_FETCH_GAP.toNanos();
    }

    int version() {
        return route.version();
    }

    /** A newer route (the password-changed event): new connections use it. */
    synchronized void use(MarketplaceRoute newer) {
        if (newer.version() > route.version()) {
            route = newer;
        }
    }

    /** A new connection, within this instance's {@link ConnectionBudget}: its permit is given back when it closes. */
    @Override
    public Connection getConnection() throws SQLException {
        budget.take(tenantKey);
        boolean opened = false;
        try {
            Connection connection = budget.track(signIn());
            opened = true;
            return connection;
        } finally {
            if (!opened) {
                budget.give();
            }
        }
    }

    private Connection signIn() throws SQLException {
        MarketplaceRoute tried = route;
        try {
            return open(tried);
        } catch (SQLException ex) {
            if (!MarketplaceDatabases.passwordRefused(ex)) {
                throw ex;
            }
            MarketplaceRoute current = newerThan(tried);
            if (current == null) {
                throw ex;
            }
            log.warn("Marketplace {}: the database refused password version {}; signing in with version {}",
                    tenantKey, tried.version(), current.version());
            return open(current);
        }
    }

    /** The route after {@code tried}: one another thread already fetched, else fetched now; null if there is none. */
    private synchronized MarketplaceRoute newerThan(MarketplaceRoute tried) {
        if (route.version() > tried.version()) {
            return route;
        }
        long now = System.nanoTime();
        if (now - lastFetchNanos < MIN_FETCH_GAP.toNanos()) {
            return null;
        }
        lastFetchNanos = now;
        Optional<MarketplaceRoute> fetched = fetch.apply(tenantKey);
        if (fetched.isPresent() && fetched.get().version() > tried.version()) {
            route = fetched.get();
            return route;
        }
        return null;
    }

    private Connection open(MarketplaceRoute r) throws SQLException {
        Properties props = new Properties();
        props.setProperty("user", r.username());
        props.setProperty("password", r.password());
        if (loginTimeoutSeconds > 0) {
            props.setProperty("loginTimeout", Integer.toString(loginTimeoutSeconds));
        }
        props.setProperty("connectTimeout", Integer.toString(CONNECT_TIMEOUT_SECONDS));
        props.setProperty("socketTimeout", Integer.toString(SOCKET_TIMEOUT_SECONDS));
        props.setProperty("tcpKeepAlive", "true");
        return DriverManager.getConnection(r.jdbcUrl(), props);
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        throw new SQLException("A marketplace's connections always use its route's login");
    }

    @Override
    public void setLoginTimeout(int seconds) {
        this.loginTimeoutSeconds = seconds;
    }

    @Override
    public int getLoginTimeout() {
        return loginTimeoutSeconds;
    }
}
