package com.multivendor.marketplace.shared.persistence.tenant;

import com.multivendor.marketplace.shared.kernel.tenant.TenantContext;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One database per marketplace ({@code mvm_t_<slug>}). Inside it each service has its own schema, named after the
 * service ({@code order_service}). Where the database is and which login opens it come from a {@link MarketplaceRoute}
 * (tenant-service decides both): one login per marketplace, owner of that database only, so a marketplace's login can
 * never reach another marketplace. No database ever holds two marketplaces' records.
 *
 * <p>The pool Spring Boot configured connects to the control-plane database {@code mvm_platform}, where the service
 * owns two schemas and nothing else: {@link #platformSchema()} ({@code order_platform}: outbox of platform events, the
 * marketplaces it holds) and, for services the super-admin uses, {@link #consoleSchema()} ({@code auth_console}: the
 * super-admin's own data). The super-admin is not a marketplace and has no marketplace database.
 *
 * <p>Connections, with the marketplace's login. Requests use a small pool per marketplace, opened on first use, whose
 * idle connections close after {@link #IDLE}: a quiet marketplace holds no connection. Work that visits every
 * marketplace (the outbox relay's sweep, purges, job runs) closes the connections it used when it is done
 * ({@link TenantRoutingDataSource#visiting}), and migrations use {@link #direct} connections, so neither leaves a
 * connection per marketplace behind. Connections grow with the
 * marketplaces in use, not with the marketplaces that exist.
 *
 * <p>Limits ({@link Settings}): at most {@code poolSize} connections per marketplace and {@code maxConnections} across
 * all marketplaces per instance ({@link ConnectionBudget}; when it is full, idle connections of the least recently
 * used marketplace are closed for the one waiting). A request waits at most {@code connectionWait} for a connection,
 * then gets 503 {@code MARKETPLACE_BUSY} with {@code Retry-After}. Pools unused for {@code unusedAfter} are closed,
 * and at most {@code maxPools} are kept (least recently used closed first).
 */
public class MarketplaceDatabases implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(MarketplaceDatabases.class);
    private static final Pattern URL = Pattern.compile("^(jdbc:postgresql://[^/]+/)([^?]*)(.*)$");
    private static final Pattern ROLE = Pattern.compile("^[a-z_][a-z0-9_]{0,62}$");
    public static final String PREFIX = "mvm_t_";
    static final long IDLE = 20_000;
    /** Connections are replaced after this long (below PgBouncer's and PostgreSQL's own limits). */
    static final long MAX_LIFETIME = 10 * 60_000;
    /** A connection held longer than this is logged with the stack of the code that took it. */
    static final long LEAK_WARNING = 60_000;
    /** The service's own pool keeps this many idle connections: it holds only platform tables now. */
    static final int BASE_MIN_IDLE = 2;

    private final HikariDataSource base;
    private final String schema;
    private final String platformSchema;
    private final String consoleSchema;
    private final Settings settings;
    private final ConnectionBudget budget;
    private final Map<String, Pool> pools = new ConcurrentHashMap<>();
    private final java.util.concurrent.ScheduledExecutorService housekeeper;
    private volatile MarketplaceRoutes routes;

    /**
     * @param poolSize       most connections one instance keeps to one marketplace's database
     * @param maxConnections most connections one instance keeps to all marketplace databases together
     * @param maxPools       most marketplace pools one instance keeps open
     * @param connectionWait longest a request waits for a connection before a 503
     * @param unusedAfter    a pool unused this long is closed
     */
    public record Settings(int poolSize, int maxConnections, int maxPools, java.time.Duration connectionWait, java.time.Duration unusedAfter) {

        public static Settings defaults(int poolSize) {
            return new Settings(poolSize, 20, 50, java.time.Duration.ofSeconds(2), java.time.Duration.ofMinutes(5));
        }
    }

    /**
     * @param base     the service's own pool
     * @param service  the service's name ({@code order-service}); its schema in every marketplace database
     * @param poolSize most connections one instance keeps to one marketplace's database
     */
    public MarketplaceDatabases(HikariDataSource base, String service, int poolSize) {
        this(base, service, Settings.defaults(poolSize));
    }

    public MarketplaceDatabases(HikariDataSource base, String service, Settings settings) {
        this.base = base;
        if (base.getMinimumIdle() < 0 && base.getHikariPoolMXBean() == null) {   // not configured, pool not started
            base.setMinimumIdle(BASE_MIN_IDLE);
        }
        this.schema = schemaFor(service);
        this.platformSchema = platformSchemaFor(service);
        this.consoleSchema = consoleSchemaFor(service);
        this.settings = settings;
        this.budget = new ConnectionBudget(settings.maxConnections(), settings.connectionWait(), this::reclaimIdleExcept);
        this.routes = new DerivedRoutes(base);
        this.housekeeper = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform()
                .name("marketplace-pools").daemon().factory());
        long every = Math.max(1, Math.min(30, settings.unusedAfter().toSeconds() / 4));
        this.housekeeper.scheduleWithFixedDelay(this::closeUnusedPools, every, every, java.util.concurrent.TimeUnit.SECONDS);
    }

    public Settings settings() {
        return settings;
    }

    /** Open marketplace pools, and connections open to marketplace databases, on this instance. */
    public int openPools() {
        return pools.size();
    }

    public int openConnections() {
        return budget.open();
    }

    /** Where the marketplaces' databases are: tenant-service's routes in a running service ({@link DerivedRoutes} until set). */
    public void useRoutes(MarketplaceRoutes routes) {
        this.routes = routes;
    }

    public MarketplaceRoutes routes() {
        return routes;
    }

    /** {@code order-service} → {@code order_platform}: the service's own tables in {@code mvm_platform}. */
    public static String platformSchemaFor(String service) {
        return schemaFor(service.replaceFirst("-service$", "") + "_platform");
    }

    /** {@code auth-service} → {@code auth_console}: the super-admin's data in {@code mvm_platform}. */
    public static String consoleSchemaFor(String service) {
        return schemaFor(service.replaceFirst("-service$", "") + "_console");
    }

    /** This service's own schema in {@code mvm_platform}. */
    public String platformSchema() {
        return platformSchema;
    }

    /** The super-admin's schema of this service in {@code mvm_platform}. */
    public String consoleSchema() {
        return consoleSchema;
    }

    /** {@code order-service} → {@code order_service}. */
    public static String schemaFor(String service) {
        String name = service.toLowerCase(java.util.Locale.ROOT).replace('-', '_');
        if (!ROLE.matcher(name).matches()) {
            throw new IllegalArgumentException("Not a usable schema name: " + service);
        }
        return name;
    }

    /** The marketplace's database name, as its route gives it. */
    public String databaseOf(String tenantKey) {
        return route(tenantKey).database();
    }

    private MarketplaceRoute route(String tenantKey) {
        return routes.find(tenantKey).orElseThrow(() ->
                new IllegalStateException("Marketplace " + tenantKey + " has no database yet; tenant-service creates it"));
    }

    /** This service's schema inside every marketplace database. */
    public String schema() {
        return schema;
    }

    public HikariDataSource base() {
        return base;
    }

    /** The pool for the marketplace's database; opened on first use. */
    public DataSource pool(String tenantKey) {
        return pool(TenantContext.normalize(tenantKey), route(tenantKey)).data;
    }

    private Pool pool(String key, MarketplaceRoute route) {
        Pool pool = pools.computeIfAbsent(key, k -> open(k, route));
        pool.connector.use(route);
        return pool;
    }

    /**
     * A connection to the marketplace's database. If PostgreSQL refuses the password (it was just changed), the pool's
     * {@link RouteConnector} fetches the route and signs in with the new one; connections already open are not affected.
     * If none comes free within {@link Settings#connectionWait}, throws an {@link SQLException} caused by
     * {@link MarketplaceBusyException} (503 for this request).
     */
    public Connection connect(String tenantKey) throws SQLException {
        String key = TenantContext.normalize(tenantKey);
        for (int attempt = 0; ; attempt++) {
            Pool pool = pool(key, route(key));
            pool.lastUsed = System.nanoTime();
            try {
                return pool.data.getConnection();
            } catch (SQLException ex) {
                if (pool.data.isClosed() && attempt == 0) {   // closed as unused at this very moment: open it again
                    pools.remove(key, pool);
                    continue;
                }
                throw busyOrAsIs(key, ex);
            }
        }
    }

    /**
     * The pool's wait ran out: busy (this marketplace's share or the instance's budget in use), unless the database
     * could not be reached at all, which stays a database failure.
     */
    private static SQLException busyOrAsIs(String key, SQLException ex) {
        if (!(ex instanceof java.sql.SQLTransientConnectionException)) {
            return ex;
        }
        for (Throwable t = ex.getCause(); t != null; t = t.getCause()) {
            if (t instanceof MarketplaceBusyException) {
                return ex;
            }
            if (t instanceof SQLException && !(t instanceof java.sql.SQLTransientConnectionException)) {
                return ex;                                   // e.g. connection refused: the database is down
            }
        }
        MarketplaceBusyException reason = new MarketplaceBusyException(key, "every connection of its share is in use");
        reason.initCause(ex);
        return new java.sql.SQLTransientConnectionException(ex.getMessage(), ex.getSQLState(), reason);
    }

    /** Closes idle connections of the least recently used marketplace other than {@code key}, so it can open one. */
    private void reclaimIdleExcept(String key) {
        pools.entrySet().stream()
                .filter(e -> !e.getKey().equals(key))
                .filter(e -> e.getValue().idle() > 0)
                .min(java.util.Comparator.comparingInt((Map.Entry<String, Pool> e) -> e.getValue().active() > 0 ? 1 : 0)
                        .thenComparingLong(e -> e.getValue().lastUsed))
                .ifPresent(e -> {
                    log.debug("Connection budget full: closing idle connections of marketplace {} for {}", e.getKey(), key);
                    e.getValue().data.getHikariPoolMXBean().softEvictConnections();
                });
    }

    /** Closes pools unused for {@link Settings#unusedAfter}, and the least recently used ones beyond {@link Settings#maxPools}. */
    void closeUnusedPools() {
        try {
            long now = System.nanoTime();
            long unused = settings.unusedAfter().toNanos();
            pools.forEach((key, pool) -> {
                if (pool.active() == 0 && now - pool.lastUsed > unused) {
                    closePool(key, pool, "unused for " + settings.unusedAfter());
                }
            });
            int extra = pools.size() - settings.maxPools();
            if (extra > 0) {
                pools.entrySet().stream()
                        .filter(e -> e.getValue().active() == 0)
                        .sorted(java.util.Comparator.comparingLong(e -> e.getValue().lastUsed))
                        .limit(extra)
                        .toList()
                        .forEach(e -> closePool(e.getKey(), e.getValue(), "more than " + settings.maxPools() + " pools open"));
            }
        } catch (RuntimeException ex) {
            log.warn("Closing unused marketplace pools failed", ex);
        }
    }

    private void closePool(String key, Pool pool, String why) {
        if (pools.remove(key, pool)) {
            log.debug("Closing the pool of marketplace {}: {}", key, why);
            pool.data.close();
        }
    }

    /** The password was changed: fetch the route now and give new connections the new password. */
    public void passwordChanged(String tenantKey) {
        String key = TenantContext.normalize(tenantKey);
        routes.refresh(key).ifPresent(route -> {
            Pool pool = pools.get(key);
            if (pool != null) {
                pool.connector.use(route);
            }
        });
    }

    /**
     * True when the sign-in was refused for its password: {@code 28P01} from PostgreSQL, or {@code 08P01} with
     * "authentication failed" from PgBouncer, which checks the password itself.
     */
    static boolean passwordRefused(Throwable ex) {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (t instanceof SQLException sql) {
                if ("28P01".equals(sql.getSQLState())) {
                    return true;
                }
                if ("08P01".equals(sql.getSQLState()) && sql.getMessage() != null
                        && sql.getMessage().toLowerCase(java.util.Locale.ROOT).contains("authentication failed")) {
                    return true;
                }
            }
        }
        return false;
    }


    private Pool open(String key, MarketplaceRoute route) {
        RouteConnector connector = new RouteConnector(key, route, k -> routes.refresh(k), budget);
        HikariConfig config = new HikariConfig();
        config.setDataSource(connector);
        config.setPoolName(schema + "-" + route.database());
        config.setMaximumPoolSize(settings.poolSize());
        config.setMinimumIdle(0);
        config.setIdleTimeout(IDLE);
        config.setConnectionTimeout(settings.connectionWait().toMillis());
        config.setMaxLifetime(MAX_LIFETIME);
        config.setLeakDetectionThreshold(LEAK_WARNING);
        config.setInitializationFailTimeout(-1);   // a missing database fails the request, not the pool
        return new Pool(new HikariDataSource(config), connector);
    }

    /** Closes the marketplace pool's idle connections now (ones in use close when returned). */
    void release(String tenantKey) {
        Pool pool = pools.get(TenantContext.normalize(tenantKey));
        if (pool != null && pool.data.getHikariPoolMXBean() != null) {
            pool.data.getHikariPoolMXBean().softEvictConnections();
        }
    }

    /**
     * A data source whose every connection is opened for the caller and really closed after it, for work that
     * visits every marketplace (see the class comment).
     */
    public DataSource direct(String tenantKey) {
        MarketplaceRoute route = route(tenantKey);
        return new org.springframework.jdbc.datasource.DriverManagerDataSource(route.directJdbcUrl(), route.username(), route.password());
    }

    /** A marketplace pool, what opens its connections, and when it was last used ({@link System#nanoTime}). */
    private static final class Pool {
        final HikariDataSource data;
        final RouteConnector connector;
        volatile long lastUsed = System.nanoTime();

        Pool(HikariDataSource data, RouteConnector connector) {
            this.data = data;
            this.connector = connector;
        }

        int active() {
            var mx = data.getHikariPoolMXBean();
            return mx == null ? 0 : mx.getActiveConnections();
        }

        int idle() {
            var mx = data.getHikariPoolMXBean();
            return mx == null ? 0 : mx.getIdleConnections();
        }
    }

    static String urlFor(String baseUrl, String db) {
        Matcher m = URL.matcher(baseUrl);
        if (!m.matches()) {
            throw new IllegalStateException("Marketplace databases need a PostgreSQL JDBC URL");
        }
        return m.group(1) + db + m.group(3);
    }

    /** True once tenant-service has created the marketplace's database. */
    public boolean exists(String tenantKey) {
        return routes.find(tenantKey).isPresent();
    }

    /** True when this service may create a marketplace's database itself: tests only (derived routes and a superuser login). */
    public boolean mayCreate() {
        if (!routes.derived()) {
            return false;
        }
        try (Connection c = base.getConnection(); Statement st = c.createStatement();
             var rs = st.executeQuery("select rolsuper from pg_roles where rolname = current_user")) {
            return rs.next() && rs.getBoolean(1);
        } catch (SQLException ex) {
            return false;
        }
    }

    /**
     * Creates the marketplace's database if it does not exist, with the given logins allowed to connect and
     * create their schema in it, and nobody else. Safe to repeat (grants are reapplied, e.g. for a new service).
     * Runs outside any transaction: PostgreSQL cannot create a database inside one.
     *
     * @param admin a pool whose login may create databases (a superuser in tests)
     */
    public static void create(HikariDataSource admin, String tenantKey, List<String> serviceRoles) {
        String db = DerivedRoutes.databaseOf(tenantKey);
        for (String role : serviceRoles) {
            if (!ROLE.matcher(role).matches()) {
                throw new IllegalArgumentException("Not a usable role name: " + role);
            }
        }
        try (Connection c = admin.getConnection(); Statement st = c.createStatement()) {
            boolean exists;
            try (var rs = st.executeQuery("select 1 from pg_database where datname = '" + db + "'")) {
                exists = rs.next();
            }
            if (!exists) {
                try {
                    st.execute("create database \"" + db + "\"");
                    log.info("Created marketplace database {}", db);
                } catch (SQLException ex) {
                    if (!"42P04".equals(ex.getSQLState())) {     // created by someone else at the same moment
                        throw ex;
                    }
                }
            }
            st.execute("revoke all on database \"" + db + "\" from public");
            for (String role : serviceRoles) {
                boolean known;
                try (var rs = st.executeQuery("select 1 from pg_roles where rolname = '" + role + "'")) {
                    known = rs.next();
                }
                if (known) {
                    st.execute("grant connect, create, temporary on database \"" + db + "\" to \"" + role + "\"");
                } else {
                    log.warn("No database login {}: it cannot use marketplace database {} until it exists and the grant is repeated", role, db);
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Could not create the marketplace's database " + db, ex);
        }
        try (Connection c = DriverManager.getConnection(urlFor(admin.getJdbcUrl(), db), admin.getUsername(), admin.getPassword());
             Statement st = c.createStatement()) {
            // pg_trgm (substring search indexes) once per database, so services' migrations need not race to create it.
            st.execute("create extension if not exists pg_trgm");
            st.execute("revoke create on schema public from public");
        } catch (SQLException ex) {
            throw new IllegalStateException("Could not prepare the marketplace's database " + db, ex);
        }
    }

    @Override
    public void close() {
        housekeeper.shutdownNow();
        pools.values().forEach(p -> p.data.close());
        pools.clear();
    }
}
