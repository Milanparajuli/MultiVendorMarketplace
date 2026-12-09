package com.multivendor.marketplace.shared.persistence.tenant;

import com.multivendor.marketplace.shared.kernel.tenant.TenantContext;
import org.springframework.jdbc.datasource.DelegatingDataSource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Points every borrowed connection at the current tenant's schema ({@code search_path = t_<id>, public}).
 * Without a current tenant it points at {@code no_tenant}, an empty schema: platform tables in {@code public}
 * (outbox, inbox, tenant registry) still work, tenant tables do not exist, so a missing tenant fails instead
 * of reaching another tenant's rows. The path is set on every borrow, never trusted from the pool.
 * JPA, MyBatis and JdbcClient all use this data source, so none can bypass it.
 */
public class TenantSchemaDataSource extends DelegatingDataSource {

    public static final String NO_TENANT = "no_tenant";

    public TenantSchemaDataSource(DataSource target) {
        super(target);
    }

    @Override
    public Connection getConnection() throws SQLException {
        return route(super.getConnection());
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        return route(super.getConnection(username, password));
    }

    private static Connection route(Connection connection) throws SQLException {
        String tenant = TenantContext.current();
        // Schema names come only from TenantContext.schemaOf (a UUID or "platform"), never from input text.
        String schema = tenant == null ? NO_TENANT : TenantContext.schemaOf(tenant);
        try (Statement statement = connection.createStatement()) {
            statement.execute("set search_path to \"" + schema + "\", public");
        } catch (SQLException ex) {
            connection.close();
            throw ex;
        }
        return connection;
    }
}
