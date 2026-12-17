package com.multivendor.marketplace.shared.persistence.tenant;

import liquibase.Scope;
import liquibase.UpdateSummaryOutputEnum;
import liquibase.changelog.ChangeLogParameters;
import liquibase.command.CommandScope;
import liquibase.command.core.UpdateCommandStep;
import liquibase.command.core.helpers.DbUrlConnectionArgumentsCommandStep;
import liquibase.command.core.helpers.ShowSummaryArgument;
import liquibase.database.Database;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.parser.ChangeLogParserFactory;
import liquibase.resource.ClassLoaderResourceAccessor;
import liquibase.resource.ResourceAccessor;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Brings one schema of one database up to date with Liquibase changelogs: a marketplace's schema for this service
 * ({@code db/changelog/tenant.yaml} plus the shared outbox/inbox/job tables), or the super-admin's schema.
 *
 * <ul>
 *   <li>One run per (database, schema) at a time, across every instance: a PostgreSQL advisory lock, which the
 *       server releases if the process dies, so a crash never leaves the schema locked. While holding it, a lock
 *       row Liquibase left behind is cleared.</li>
 *   <li>The change history ({@code databasechangelog}) lives in the schema itself: every service has its own schema
 *       in a marketplace's database, and a shared table in {@code public} would mix them.</li>
 *   <li>Changes are formatted SQL; never edit one that has run (its checksum is verified), add a new one.</li>
 * </ul>
 */
public class SchemaMigrator {

    /** The service's changes for each marketplace schema. */
    public static final String TENANT_CHANGELOG = "db/changelog/tenant.yaml";
    /** Tables every service keeps per marketplace (outbox, inbox, job state), from shared-persistence. */
    public static final String SHARED_TENANT_CHANGELOG = "db/changelog/shared/tenant.yaml";

    static {
        // Liquibase may send anonymous usage data; nothing leaves this platform unless someone turns it on.
        if (System.getProperty("liquibase.analytics.enabled") == null && System.getenv("LIQUIBASE_ANALYTICS_ENABLED") == null) {
            System.setProperty("liquibase.analytics.enabled", "false");
        }
    }

    /** The outcome of a run: how many changes the schema has had in total, and the last one. */
    public record Outcome(int changeSets, String lastChangeSet) {
    }

    private final List<String> changelogs;
    private final ResourceAccessor resources;
    private final int expected;

    public SchemaMigrator(List<String> changelogs) {
        this.changelogs = List.copyOf(changelogs);
        this.resources = new ClassLoaderResourceAccessor(SchemaMigrator.class.getClassLoader());
        this.expected = changelogs.stream().mapToInt(this::count).sum();
    }

    /** How many changes a schema has once this version of the service has migrated it. */
    public int expectedChangeSets() {
        return expected;
    }

    /**
     * Migrates {@code schema} of the database behind {@code dataSource}, creating the schema if needed.
     *
     * @param lockWait how long to wait for another run on the same schema; {@code null} to not wait
     * @return the outcome, or empty when {@code lockWait} is null and another run holds the schema
     */
    public Optional<Outcome> migrate(DataSource dataSource, String schema, Duration lockWait) {
        requireSafe(schema);
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(true);
            try (Statement st = connection.createStatement()) {
                // The marketplace login's statement and idle timeouts are for requests; a migration may build a large index.
                st.execute("set statement_timeout = 0");
                st.execute("set idle_in_transaction_session_timeout = 0");
            }
            if (!lock(connection, schema, lockWait)) {
                return Optional.empty();
            }
            try {
                createIfMissing(connection, schema);
                try (Statement st = connection.createStatement()) {
                    st.execute("set search_path to \"" + schema + "\", public");
                }
                clearStaleLock(connection, schema);
                for (String changelog : changelogs) {
                    update(connection, schema, changelog);
                }
                return Optional.of(outcome(connection, schema));
            } finally {
                unlock(connection, schema);
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Could not migrate schema " + schema + ": " + ex.getMessage(), ex);
        }
    }

    private static boolean lock(Connection connection, String schema, Duration wait) throws SQLException {
        if (wait == null) {
            try (PreparedStatement ps = connection.prepareStatement("select pg_try_advisory_lock(hashtext(current_database() || '/' || ?))")) {
                ps.setString(1, schema);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    return rs.getBoolean(1);
                }
            }
        }
        try (Statement st = connection.createStatement()) {
            st.execute("set lock_timeout = '" + Math.max(1, wait.toMillis()) + "ms'");
        }
        try (PreparedStatement ps = connection.prepareStatement("select pg_advisory_lock(hashtext(current_database() || '/' || ?))")) {
            ps.setString(1, schema);
            ps.execute();
        } finally {
            try (Statement st = connection.createStatement()) {
                st.execute("reset lock_timeout");
            }
        }
        return true;
    }

    /** Checked first: "create schema if not exists" needs CREATE on the database even when the schema exists. */
    private static void createIfMissing(Connection connection, String schema) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("select 1 from pg_namespace where nspname = ?")) {
            ps.setString(1, schema);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return;
                }
            }
        }
        try (Statement st = connection.createStatement()) {
            st.execute("create schema if not exists \"" + schema + "\"");
        }
    }

    private static void unlock(Connection connection, String schema) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("select pg_advisory_unlock(hashtext(current_database() || '/' || ?))")) {
            ps.setString(1, schema);
            ps.execute();
        }
    }

    /** Only the advisory lock's holder gets here, so a set Liquibase lock is a leftover of a run that died. */
    private static void clearStaleLock(Connection connection, String schema) throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.execute("""
                    do $$ begin
                      if to_regclass('"%1$s".databasechangeloglock') is not null then
                        update "%1$s".databasechangeloglock set locked = false, lockgranted = null, lockedby = null where locked;
                      end if;
                    end $$""".formatted(schema));
        }
    }

    private void update(Connection connection, String schema, String changelog) {
        try {
            Database database = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(connection));
            database.setDefaultSchemaName(schema);
            database.setLiquibaseSchemaName(schema);
            Scope.child(Map.of(Scope.Attr.resourceAccessor.name(), resources), () -> new CommandScope(UpdateCommandStep.COMMAND_NAME)
                    .addArgumentValue(DbUrlConnectionArgumentsCommandStep.DATABASE_ARG, database)
                    .addArgumentValue(UpdateCommandStep.CHANGELOG_FILE_ARG, changelog)
                    .addArgumentValue(ShowSummaryArgument.SHOW_SUMMARY_OUTPUT, UpdateSummaryOutputEnum.LOG)
                    .execute());
        } catch (Exception ex) {
            throw new IllegalStateException("Changelog " + changelog + " failed in schema " + schema + ": " + rootMessage(ex), ex);
        }
    }

    private static Outcome outcome(Connection connection, String schema) throws SQLException {
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery("select count(*), (select id from \"" + schema + "\".databasechangelog order by orderexecuted desc limit 1) from \""
                     + schema + "\".databasechangelog")) {
            rs.next();
            return new Outcome(rs.getInt(1), rs.getString(2));
        }
    }

    private int count(String changelog) {
        try {
            return Scope.child(Map.of(Scope.Attr.resourceAccessor.name(), resources), () -> ChangeLogParserFactory.getInstance()
                    .getParser(changelog, resources)
                    .parse(changelog, new ChangeLogParameters(), resources)
                    .getChangeSets().size());
        } catch (Exception ex) {
            throw new IllegalStateException("Cannot read changelog " + changelog + ": " + rootMessage(ex), ex);
        }
    }

    /** Schema names are this service's name or "platform", never input; refuse anything that could break the quoting. */
    private static void requireSafe(String schema) {
        if (!schema.matches("^[a-z_][a-z0-9_]{0,62}$")) {
            throw new IllegalArgumentException("Unexpected schema name " + schema);
        }
    }

    private static String rootMessage(Throwable ex) {
        Throwable t = ex;
        while (t.getCause() != null && t.getCause() != t) {
            t = t.getCause();
        }
        return t.getMessage();
    }
}
