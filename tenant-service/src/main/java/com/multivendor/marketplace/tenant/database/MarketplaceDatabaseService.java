package com.multivendor.marketplace.tenant.database;

import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.PqcBox;
import com.multivendor.marketplace.shared.kernel.tenant.TenantContext;
import com.multivendor.marketplace.shared.kernel.tenant.TenantDirectoryClient;
import com.multivendor.marketplace.shared.kernel.tenant.TenantErrorCode;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.persistence.event.OutboxPublisher;
import com.multivendor.marketplace.tenant.TenancyErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Each marketplace's database and its one login (docs/architecture/target-architecture.md section 6).
 *
 * <ul>
 *   <li>Database {@code mvm_t_<slug>}, owned by the marketplace's login: it sees and changes everything in it, and can open
 *       no other database (CONNECT is revoked from PUBLIC on every database).</li>
 *   <li>The root database login ({@code mvm.tenant.database.admin-*}, {@code mvm_admin}) creates both, becomes a member of
 *       every marketplace login (so it reaches every marketplace database) and changes passwords. Services never use it.</li>
 *   <li>Passwords are generated here, never shown, and sealed with ML-KEM-1024 + AES-256-GCM ({@link PqcBox}) to this
 *       service's key ({@link KemKeyStore}); each service receives them sealed to its own key.</li>
 * </ul>
 */
@Service
public class MarketplaceDatabaseService {

    public static final String PASSWORD_CHANGED = "tenant.database-password-changed";
    private static final Logger log = LoggerFactory.getLogger(MarketplaceDatabaseService.class);
    private static final Pattern USERNAME = Pattern.compile("^[a-z][a-z0-9_]{0,62}$");
    private static final Pattern URL = Pattern.compile("^(jdbc:postgresql://[^/?]+/)([^?]*)(\\?.*)?$");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcClient jdbc;
    private final KemKeyStore keys;
    private final OutboxPublisher outbox;
    private final AuditTrail audit;
    private final Clock clock;
    private final String platformServer;
    private final String platformAdmin;
    private final String platformAdminPassword;
    private final String poolerUrl;
    private final LoginLimits limits;

    /**
     * What each marketplace login may use on its server, set when it is created and again at every start (so a
     * change reaches existing marketplaces): a backstop under the services' own connection budgets and PgBouncer.
     *
     * @param connectionLimit       most sessions at once (requests through PgBouncer, plus migrations, which connect directly)
     * @param statementTimeout      a statement running longer is stopped (migrations switch it off for their session)
     * @param idleInTransaction     a session that opened a transaction and went quiet this long is closed
     * @param idleSession           a session idle this long is closed
     */
    public record LoginLimits(int connectionLimit, java.time.Duration statementTimeout, java.time.Duration idleInTransaction,
                              java.time.Duration idleSession) {
    }

    public MarketplaceDatabaseService(JdbcClient jdbc, KemKeyStore keys, OutboxPublisher outbox, AuditTrail audit, Clock clock,
                                      @Value("${mvm.tenant.database.admin-url}") String adminUrl,
                                      @Value("${mvm.tenant.database.admin-username}") String adminUsername,
                                      @Value("${mvm.tenant.database.admin-password}") String adminPassword,
                                      @Value("${mvm.tenant.database.pooler-url:}") String poolerUrl,
                                      @Value("${mvm.tenant.database.connection-limit:30}") int connectionLimit,
                                      @Value("${mvm.tenant.database.statement-timeout:30s}") java.time.Duration statementTimeout,
                                      @Value("${mvm.tenant.database.idle-in-transaction-timeout:30s}") java.time.Duration idleInTransaction,
                                      @Value("${mvm.tenant.database.idle-session-timeout:15m}") java.time.Duration idleSession) {
        this.jdbc = jdbc;
        this.keys = keys;
        this.outbox = outbox;
        this.audit = audit;
        this.clock = clock;
        this.platformServer = serverOf(adminUrl).orElseThrow(() ->
                new IllegalStateException("mvm.tenant.database.admin-url must be a PostgreSQL JDBC URL"));
        this.platformAdmin = adminUsername;
        this.platformAdminPassword = adminPassword;
        this.poolerUrl = blankToNull(poolerUrl);
        if (this.poolerUrl != null && !this.poolerUrl.matches("^jdbc:postgresql://[^/?]+/$")) {
            throw new IllegalStateException("mvm.tenant.database.pooler-url must look like jdbc:postgresql://pgbouncer:6432/");
        }
        this.limits = new LoginLimits(connectionLimit, statementTimeout, idleInTransaction, idleSession);
    }

    /**
     * PgBouncer in transaction mode hands one server connection to many services in turn, and each service relies on
     * its own {@code search_path}. PgBouncer can restore it only when PostgreSQL reports it, which PostgreSQL 18 does
     * and 17 does not: on 17, a service would read another service's tables (measured: half the queries). So with a
     * pooler configured, tenant-service refuses to start on an older server.
     */
    @jakarta.annotation.PostConstruct
    void checkPooler() {
        if (poolerUrl == null) {
            return;
        }
        try (Connection c = DriverManager.getConnection(platformServer + "postgres", platformAdmin, platformAdminPassword);
             Statement st = c.createStatement(); var rs = st.executeQuery("show server_version_num")) {
            rs.next();
            int version = Integer.parseInt(rs.getString(1));
            if (version < 180000) {
                throw new IllegalStateException("mvm.tenant.database.pooler-url is set but the database server runs PostgreSQL "
                        + version / 10000 + ": PgBouncer in transaction mode needs PostgreSQL 18 or later (search_path reporting). "
                        + "Upgrade the server, or leave pooler-url empty.");
            }
            log.info("Marketplace requests go through the pooler {} (PostgreSQL {})", poolerUrl, version / 10000);
        } catch (SQLException ex) {
            throw new IllegalStateException("Could not check the database server's version: " + ex.getMessage(), ex);
        }
    }

    public LoginLimits limits() {
        return limits;
    }

    /** {@code my-shop} → {@code mvm_t_my_shop}. A slug cannot change, so neither can the name. */
    public static String databaseFor(String slug) {
        return "mvm_t_" + slug.replace('-', '_');
    }

    /**
     * @param platformServer true: "Use this platform's database server"; false: {@code jdbcUrl} and that server's admin login
     */
    public record ServerChoice(boolean platformServer, String jdbcUrl, String adminUsername, String adminPassword) {
        public static ServerChoice platform() {
            return new ServerChoice(true, null, null, null);
        }

        @Override
        public String toString() {
            return "ServerChoice[platformServer=" + platformServer + ", jdbcUrl=" + jdbcUrl + ", adminUsername=" + adminUsername + "]";
        }
    }

    /** What the console shows. Never the password. */
    public record DatabaseView(String database, String username, String server, boolean platformServer, int passwordVersion,
                               Instant passwordChangedAt, Instant readyAt) {
    }

    /**
     * Checks the choice against the server and records the route, with a new password, in the marketplace's creation
     * transaction. The database and login are made by {@link #provision} after the commit.
     */
    public void plan(UUID tenantId, String slug, String username, ServerChoice choice) {
        String login = username == null ? "" : username.strip();
        if (!USERNAME.matcher(login).matches() || login.startsWith("mvm_") || login.startsWith("pg_")) {
            throw new BusinessException(TenancyErrorCode.DATABASE_USERNAME_INVALID);
        }
        String server = choice.platformServer() ? platformServer : serverOf(choice.jdbcUrl()).orElseThrow(() ->
                new BusinessException(TenancyErrorCode.DATABASE_SERVER_INVALID));
        String admin = choice.platformServer() ? platformAdmin : blankToNull(choice.adminUsername());
        String adminPassword = choice.platformServer() ? platformAdminPassword : choice.adminPassword();
        if (admin == null || adminPassword == null || adminPassword.isEmpty()) {
            throw new BusinessException(TenancyErrorCode.DATABASE_SERVER_INVALID);
        }
        String database = databaseFor(slug);
        boolean taken = jdbc.sql("select count(*) from tenant_database_routes where server_url = :s and (username = :u or database_name = :d)")
                .param("s", server).param("u", login).param("d", database).query(Long.class).single() > 0;
        if (taken) {
            throw new BusinessException(TenancyErrorCode.DATABASE_USERNAME_TAKEN);
        }
        checkServer(server, admin, adminPassword, login, database);

        Instant now = clock.instant();
        jdbc.sql("""
                        insert into tenant_database_routes (tenant_id, server_url, database_name, username, password_sealed, password_version,
                            password_changed_at, platform_server, admin_username, admin_password_sealed, created_at)
                        values (:id, :server, :db, :user, :sealed, 1, :now, :platform, :admin, :adminSealed, :now)""")
                .param("id", tenantId).param("server", server).param("db", database).param("user", login)
                .param("sealed", PqcBox.seal(keys.publicKey(), newPassword(), passwordContext(tenantId)))
                .param("now", Timestamp.from(now)).param("platform", choice.platformServer())
                .param("admin", choice.platformServer() ? null : admin)
                .param("adminSealed", choice.platformServer() ? null : PqcBox.seal(keys.publicKey(), adminPassword, adminContext(tenantId)))
                .update();
    }

    /**
     * Creates the marketplace's login and database if missing, and makes the login's password the stored one. Safe to
     * repeat; runs outside any transaction (PostgreSQL cannot create a database inside one).
     */
    public void provision(UUID tenantId) {
        Route route = load(tenantId).orElseThrow(() -> new IllegalStateException("Marketplace " + tenantId + " has no database route"));
        String password = open(route.passwordSealed(), passwordContext(tenantId));
        try (Connection c = admin(route); Statement st = c.createStatement()) {
            boolean superuser = single(st, "select rolsuper from pg_roles where rolname = current_user");
            if (exists(st, "select 1 from pg_roles where rolname = '" + route.username() + "'")) {
                st.execute("alter role \"" + route.username() + "\" with login password " + literal(password));
            } else {
                st.execute("create role \"" + route.username() + "\" login password " + literal(password)
                        + " nosuperuser nocreatedb nocreaterole noreplication nobypassrls");
            }
            applyLimits(st, route.username());
            if (!superuser) {
                // The root login reaches every marketplace database through membership; repeating the grant is harmless.
                st.execute("grant \"" + route.username() + "\" to current_user");
            }
            if (!exists(st, "select 1 from pg_database where datname = '" + route.database() + "'")) {
                try {
                    st.execute("create database \"" + route.database() + "\" owner \"" + route.username() + "\"");
                    log.info("Created marketplace database {} owned by {}", route.database(), route.username());
                } catch (SQLException ex) {
                    if (!"42P04".equals(ex.getSQLState())) {   // created by another instance at the same moment
                        throw ex;
                    }
                }
            }
            st.execute("alter database \"" + route.database() + "\" owner to \"" + route.username() + "\"");
            st.execute("revoke all on database \"" + route.database() + "\" from public");
        } catch (SQLException ex) {
            throw new IllegalStateException("Could not create the database of marketplace " + tenantId + ": " + ex.getMessage(), ex);
        }
        // As the marketplace's own login: substring search indexes, and nobody else may create objects in public.
        try (Connection c = DriverManager.getConnection(route.serverUrl() + route.database(), route.username(), password);
             Statement st = c.createStatement()) {
            st.execute("create extension if not exists pg_trgm");
            st.execute("revoke create on schema public from public");
        } catch (SQLException ex) {
            throw new IllegalStateException("Could not prepare the database of marketplace " + tenantId + ": " + ex.getMessage(), ex);
        }
        jdbc.sql("update tenant_database_routes set ready_at = coalesce(ready_at, :now) where tenant_id = :id")
                .param("now", Timestamp.from(clock.instant())).param("id", tenantId).update();
    }

    private void applyLimits(Statement st, String login) throws SQLException {
        st.execute("alter role \"" + login + "\" connection limit " + limits.connectionLimit());
        st.execute("alter role \"" + login + "\" set statement_timeout = '" + pgDuration(limits.statementTimeout()) + "'");
        st.execute("alter role \"" + login + "\" set idle_in_transaction_session_timeout = '" + pgDuration(limits.idleInTransaction()) + "'");
        st.execute("alter role \"" + login + "\" set idle_session_timeout = '" + pgDuration(limits.idleSession()) + "'");
    }

    /** 30s, 15min, 1500ms: as PostgreSQL writes them (it keeps a role setting as given). */
    static String pgDuration(java.time.Duration d) {
        long ms = d.toMillis();
        return ms % 60_000 == 0 ? ms / 60_000 + "min" : ms % 1000 == 0 ? ms / 1000 + "s" : ms + "ms";
    }

    /**
     * For a service: the route, with the password sealed to the service's public key. Requests go through the pooler
     * when one is configured and the database is on this platform's server; migrations always go straight to it.
     */
    @Transactional(readOnly = true)
    public TenantDirectoryClient.DatabaseRoute routeFor(UUID tenantId, String servicePublicKey) {
        Route route = load(tenantId).orElseThrow(() -> new BusinessException(TenantErrorCode.TENANT_NOT_FOUND));
        if (route.readyAt() == null) {
            throw new BusinessException(TenantErrorCode.TENANT_NOT_READY);
        }
        java.security.PublicKey recipient;
        try {
            recipient = PqcBox.decodePublicKey(servicePublicKey);
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(com.multivendor.marketplace.shared.kernel.error.CommonErrorCode.VALIDATION_FAILED);
        }
        String password = open(route.passwordSealed(), passwordContext(tenantId));
        String direct = route.serverUrl() + route.database();
        String requests = route.platformServer() && poolerUrl != null ? poolerUrl + route.database() : direct;
        return new TenantDirectoryClient.DatabaseRoute(requests, route.database(), route.username(),
                PqcBox.seal(recipient, password, passwordContext(tenantId)), route.passwordVersion(), direct);
    }

    @Transactional(readOnly = true)
    public Optional<DatabaseView> describe(UUID tenantId) {
        return load(tenantId).map(r -> new DatabaseView(r.database(), r.username(), r.serverUrl(), r.platformServer(),
                r.passwordVersion(), r.passwordChangedAt(), r.readyAt()));
    }

    /**
     * A new password: stored, set on the login, and announced to every service ({@value #PASSWORD_CHANGED}). Connections
     * already open keep working; services use the new password for new ones.
     */
    @Transactional
    public DatabaseView rotate(UUID tenantId) {
        Route route = load(tenantId).orElseThrow(() -> new BusinessException(TenantErrorCode.TENANT_NOT_FOUND));
        if (route.readyAt() == null) {
            throw new BusinessException(TenantErrorCode.TENANT_NOT_READY);
        }
        String password = newPassword();
        int version = route.passwordVersion() + 1;
        Instant now = clock.instant();
        jdbc.sql("update tenant_database_routes set password_sealed = :sealed, password_version = :v, password_changed_at = :now where tenant_id = :id")
                .param("sealed", PqcBox.seal(keys.publicKey(), password, passwordContext(tenantId))).param("v", version)
                .param("now", Timestamp.from(now)).param("id", tenantId).update();
        TenantContext.run(tenantId.toString(), () -> outbox.publish(PASSWORD_CHANGED, tenantId,
                Map.of("tenantId", tenantId, "version", version)));
        audit.record("TENANT_DATABASE_PASSWORD_CHANGED", "TENANT", tenantId, Map.of("version", version));
        // Last, so a failure here rolls the stored password back and nothing changes.
        try (Connection c = admin(route); Statement st = c.createStatement()) {
            st.execute("alter role \"" + route.username() + "\" with password " + literal(password));
        } catch (SQLException ex) {
            throw new IllegalStateException("Could not change the database password of marketplace " + tenantId + ": " + ex.getMessage(), ex);
        }
        log.info("Marketplace {}: database password changed (version {})", tenantId, version);
        return new DatabaseView(route.database(), route.username(), route.serverUrl(), route.platformServer(), version, now, route.readyAt());
    }

    /** The admin login works, may create databases and logins, and the names are free. */
    private void checkServer(String server, String admin, String adminPassword, String login, String database) {
        try (Connection c = DriverManager.getConnection(server + "postgres", admin, adminPassword); Statement st = c.createStatement()) {
            boolean allowed = single(st, "select rolsuper or (rolcreatedb and rolcreaterole) from pg_roles where rolname = current_user");
            if (!allowed) {
                throw new BusinessException(TenancyErrorCode.DATABASE_SERVER_NOT_ALLOWED);
            }
            if (exists(st, "select 1 from pg_roles where rolname = '" + login + "'")) {
                throw new BusinessException(TenancyErrorCode.DATABASE_USERNAME_TAKEN);
            }
            if (exists(st, "select 1 from pg_database where datname = '" + database + "'")) {
                throw new BusinessException(TenancyErrorCode.DATABASE_NAME_TAKEN);
            }
        } catch (SQLException ex) {
            log.warn("Database server {} could not be used with login {}: {}", server, admin, ex.getMessage());
            throw new BusinessException(TenancyErrorCode.DATABASE_SERVER_UNREACHABLE);
        }
    }

    private Connection admin(Route route) throws SQLException {
        if (route.platformServer()) {
            return DriverManager.getConnection(route.serverUrl() + "postgres", platformAdmin, platformAdminPassword);
        }
        return DriverManager.getConnection(route.serverUrl() + "postgres", route.adminUsername(),
                open(route.adminPasswordSealed(), adminContext(route.tenantId())));
    }

    private Optional<Route> load(UUID tenantId) {
        return jdbc.sql("""
                        select tenant_id, server_url, database_name, username, password_sealed, password_version, password_changed_at,
                               platform_server, admin_username, admin_password_sealed, ready_at
                        from tenant_database_routes where tenant_id = :id""")
                .param("id", tenantId)
                .query((rs, n) -> new Route(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                        rs.getInt(6), rs.getTimestamp(7).toInstant(), rs.getBoolean(8), rs.getString(9), rs.getString(10),
                        rs.getTimestamp(11) == null ? null : rs.getTimestamp(11).toInstant()))
                .optional();
    }

    private String open(String sealed, String context) {
        return PqcBox.open(keys.privateKey(), sealed, context);
    }

    /** {@code jdbc:postgresql://host:5432/anything?x} → {@code jdbc:postgresql://host:5432/}. */
    static Optional<String> serverOf(String jdbcUrl) {
        if (jdbcUrl == null) {
            return Optional.empty();
        }
        Matcher m = URL.matcher(jdbcUrl.strip());
        return m.matches() ? Optional.of(m.group(1)) : Optional.empty();
    }

    private static String passwordContext(UUID tenantId) {
        return "db-password:" + tenantId;
    }

    private static String adminContext(UUID tenantId) {
        return "db-admin:" + tenantId;
    }

    /** 32 random bytes, URL-safe base64: letters, digits, '-' and '_' only. */
    private static String newPassword() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String literal(String value) {
        return "'" + value.replace("'", "''") + "'";
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static boolean exists(Statement st, String sql) throws SQLException {
        try (var rs = st.executeQuery(sql)) {
            return rs.next();
        }
    }

    private static boolean single(Statement st, String sql) throws SQLException {
        try (var rs = st.executeQuery(sql)) {
            return rs.next() && rs.getBoolean(1);
        }
    }

    private record Route(UUID tenantId, String serverUrl, String database, String username, String passwordSealed, int passwordVersion,
                         Instant passwordChangedAt, boolean platformServer, String adminUsername, String adminPasswordSealed,
                         Instant readyAt) {
    }
}
