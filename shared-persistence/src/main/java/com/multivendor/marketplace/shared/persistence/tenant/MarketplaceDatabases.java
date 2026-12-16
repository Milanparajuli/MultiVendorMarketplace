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
 * One database per marketplace ({@code mvm_t_<id>}). Inside it each service has its own schema, named after the
 * service ({@code order_service}) and owned by the service's login, so services stay as separated as their own
 * databases keep them, and no database ever holds two marketplaces' records.
 *
 * <p>The pool Spring Boot configured connects to the control-plane database {@code mvm_platform}, where the service
 * owns two schemas and nothing else: {@link #platformSchema()} ({@code order_platform}: outbox of platform events, the
 * marketplaces it holds) and, for services the super-admin uses, {@link #consoleSchema()} ({@code auth_console}: the
 * super-admin's own data). The super-admin is not a marketplace and has no marketplace database.
 *
 * <p>Connections, with the service's own login. Requests use a small pool per marketplace, opened on first use, whose
 * idle connections close after {@link #IDLE}: a quiet marketplace holds no connection. Work that visits every
 * marketplace (the outbox relay's sweep, purges, job runs) closes the connections it used when it is done
 * ({@link TenantRoutingDataSource#visiting}), and migrations use {@link #direct} connections, so neither leaves a
 * connection per marketplace behind. Connections grow with the
 * marketplaces in use, not with the marketplaces that exist.
 */
public class MarketplaceDatabases implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(MarketplaceDatabases.class);
    private static final Pattern URL = Pattern.compile("^(jdbc:postgresql://[^/]+/)([^?]*)(.*)$");
    private static final Pattern ROLE = Pattern.compile("^[a-z_][a-z0-9_]{0,62}$");
    public static final String PREFIX = "mvm_t_";
    static final long IDLE = 20_000;
    /** The service's own pool keeps this many idle connections: it holds only platform tables now. */
    static final int BASE_MIN_IDLE = 2;

    private final HikariDataSource base;
    private final String schema;
    private final String platformSchema;
    private final String consoleSchema;
    private final int poolSize;
    private final Map<String, HikariDataSource> pools = new ConcurrentHashMap<>();

    /**
     * @param base     the service's own pool
     * @param service  the service's name ({@code order-service}); its schema in every marketplace database
     * @param poolSize most connections one instance keeps to one marketplace's database
     */
    public MarketplaceDatabases(HikariDataSource base, String service, int poolSize) {
        this.base = base;
        if (base.getMinimumIdle() < 0 && base.getHikariPoolMXBean() == null) {   // not configured, pool not started
            base.setMinimumIdle(BASE_MIN_IDLE);
        }
        this.schema = schemaFor(service);
        this.platformSchema = platformSchemaFor(service);
        this.consoleSchema = consoleSchemaFor(service);
        this.poolSize = poolSize;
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

    /** The marketplace's database. Names come only from a tenant id (a UUID), never from input text. */
    public static String databaseOf(String tenantKey) {
        String key = TenantContext.normalize(tenantKey);
        if (TenantContext.PLATFORM.equals(key)) {
            throw new IllegalArgumentException("The platform has no marketplace database");
        }
        return PREFIX + key.replace("-", "");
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
        String db = databaseOf(tenantKey);
        return pools.computeIfAbsent(db, this::open);
    }

    private HikariDataSource open(String db) {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(urlFor(base.getJdbcUrl(), db));
        config.setUsername(base.getUsername());
        config.setPassword(base.getPassword());
        config.setPoolName(schema + "-" + db.substring(PREFIX.length(), PREFIX.length() + 8));
        config.setMaximumPoolSize(poolSize);
        config.setMinimumIdle(0);
        config.setIdleTimeout(IDLE);
        config.setConnectionTimeout(base.getConnectionTimeout());
        config.setInitializationFailTimeout(-1);   // a missing database fails the request, not the pool
        return new HikariDataSource(config);
    }

    /** Closes the marketplace pool's idle connections now (ones in use close when returned). */
    void release(String tenantKey) {
        HikariDataSource pool = pools.get(databaseOf(tenantKey));
        if (pool != null && pool.getHikariPoolMXBean() != null) {
            pool.getHikariPoolMXBean().softEvictConnections();
        }
    }

    /**
     * A data source whose every connection is opened for the caller and really closed after it, for work that
     * visits every marketplace (see the class comment).
     */
    public DataSource direct(String tenantKey) {
        return new org.springframework.jdbc.datasource.DriverManagerDataSource(urlFor(base.getJdbcUrl(), databaseOf(tenantKey)),
                base.getUsername(), base.getPassword());
    }

    static String urlFor(String baseUrl, String db) {
        Matcher m = URL.matcher(baseUrl);
        if (!m.matches()) {
            throw new IllegalStateException("Marketplace databases need a PostgreSQL JDBC URL");
        }
        return m.group(1) + db + m.group(3);
    }

    public boolean exists(String tenantKey) {
        try (Connection c = base.getConnection();
             var st = c.prepareStatement("select 1 from pg_database where datname = ?")) {
            st.setString(1, databaseOf(tenantKey));
            try (var rs = st.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Could not look up the marketplace's database", ex);
        }
    }

    /** True when this service's login may create databases itself (a superuser: tests and single-user setups). */
    public boolean mayCreate() {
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
     * @param admin a pool whose login may create databases (tenant-service's)
     */
    public static void create(HikariDataSource admin, String tenantKey, List<String> serviceRoles) {
        String db = databaseOf(tenantKey);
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
        pools.values().forEach(HikariDataSource::close);
        pools.clear();
    }
}
