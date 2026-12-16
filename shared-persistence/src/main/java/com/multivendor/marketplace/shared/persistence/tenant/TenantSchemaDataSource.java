package com.multivendor.marketplace.shared.persistence.tenant;

import com.multivendor.marketplace.shared.kernel.tenant.TenantContext;
import org.springframework.jdbc.datasource.DelegatingDataSource;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Hands out connections for the current marketplace only:
 * <ul>
 *   <li>a marketplace: a connection to <em>its own database</em> ({@code mvm_t_<id>}), with {@code search_path} set to
 *       this service's schema there. Another marketplace's rows are in another database, out of reach;</li>
 *   <li>the platform super-admin: the service's own database, schema {@code platform};</li>
 *   <li>no marketplace: the service's own database, schema {@code no_tenant} (empty), so platform tables in
 *       {@code public} (outbox, inbox, marketplace list) work and a forgotten tenant fails instead of reaching data.</li>
 * </ul>
 * The path is set on every borrow, never trusted from the pool. JPA, MyBatis and JdbcClient all use this data
 * source, so none can bypass it. A transaction keeps the connection it started with.
 */
public class TenantSchemaDataSource extends DelegatingDataSource implements AutoCloseable {

    public static final String NO_TENANT = "no_tenant";
    /** The marketplaces the current visit used (null outside a visit). */
    private static final ThreadLocal<java.util.Set<String>> VISITING = new ThreadLocal<>();
    private static final java.util.Set<TenantSchemaDataSource> INSTANCES = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private final TenantDatabases databases;
    /** Run before a marketplace's connection is handed out (brings its schema to this version); none until set. */
    private volatile java.util.function.Consumer<String> beforeUse;

    public TenantSchemaDataSource(TenantDatabases databases) {
        super(databases.base());
        this.databases = databases;
        INSTANCES.add(this);
    }

    public TenantDatabases databases() {
        return databases;
    }

    /** Installs the check run before a marketplace's connection is used ({@link TenantSchemas#ensureCurrent}). */
    public void beforeUse(java.util.function.Consumer<String> check) {
        this.beforeUse = check;
    }

    /**
     * Runs work that visits marketplaces one after the other (sweeps, purges, job runs): it uses their pools as
     * usual, and when it ends their idle connections are closed, instead of each marketplace keeping one open
     * between visits.
     */
    public static <T> T visiting(java.util.function.Supplier<T> work) {
        if (VISITING.get() != null) {
            return work.get();
        }
        java.util.Set<String> used = new java.util.HashSet<>();
        VISITING.set(used);
        try {
            return work.get();
        } finally {
            VISITING.remove();
            for (TenantSchemaDataSource ds : INSTANCES) {
                used.forEach(ds.databases::release);
            }
        }
    }

    public static void visiting(Runnable work) {
        visiting(() -> {
            work.run();
            return null;
        });
    }

    @Override
    public Connection getConnection() throws SQLException {
        String tenant = TenantContext.current();
        if (tenant == null) {
            return guard(route(super.getConnection(), NO_TENANT), null);
        }
        if (TenantContext.PLATFORM.equals(tenant)) {
            return guard(route(super.getConnection(), TenantContext.PLATFORM), tenant);
        }
        java.util.Set<String> visit = VISITING.get();
        if (visit != null) {
            visit.add(tenant);
        }
        java.util.function.Consumer<String> check = beforeUse;
        if (check != null) {
            check.accept(tenant);
        }
        return guard(route(databases.pool(tenant).getConnection(), databases.schema()), tenant);
    }

    /**
     * A connection belongs to the marketplace it was opened for. A transaction keeps its connection, so code that
     * switched marketplace inside one would otherwise run its SQL in the first marketplace's database: any statement
     * prepared while another marketplace is current is refused instead.
     */
    private static Connection guard(Connection connection, String owner) {
        return (Connection) java.lang.reflect.Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[]{Connection.class},
                (proxy, method, args) -> {
                    String name = method.getName();
                    if (name.equals("unwrap") && args[0] == Connection.class) {
                        return proxy;
                    }
                    if ((name.equals("createStatement") || name.equals("prepareStatement") || name.equals("prepareCall")
                            || name.equals("nativeSQL")) && !java.util.Objects.equals(owner, TenantContext.current())) {
                        throw new SQLException("Connection of marketplace " + owner + " used while marketplace "
                                + TenantContext.current() + " is current; switch marketplace outside the transaction", "08TEN");
                    }
                    try {
                        return method.invoke(connection, args);
                    } catch (java.lang.reflect.InvocationTargetException ex) {
                        throw ex.getCause();
                    }
                });
    }

    /** Other logins are not supported: every connection uses the service's own login. */
    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        throw new SQLException("Connections with another login are not supported");
    }

    private static Connection route(Connection connection, String schema) throws SQLException {
        // Schema names are this service's name, "platform" or "no_tenant": never input text.
        try (Statement statement = connection.createStatement()) {
            statement.execute("set search_path to \"" + schema + "\", public");
        } catch (SQLException ex) {
            connection.close();
            throw ex;
        }
        return connection;
    }

    @Override
    public void close() {
        INSTANCES.remove(this);
        databases.close();
        databases.base().close();
    }
}
