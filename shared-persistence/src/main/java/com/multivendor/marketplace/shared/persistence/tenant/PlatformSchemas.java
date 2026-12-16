package com.multivendor.marketplace.shared.persistence.tenant;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/** A service's schema in {@code mvm_platform}: created only when missing, so a login without CREATE is fine once it exists. */
public final class PlatformSchemas {

    private PlatformSchemas() {
    }

    public static void ensure(DataSource dataSource, String schema) {
        if (!schema.matches("^[a-z_][a-z0-9_]{0,62}$")) {
            throw new IllegalArgumentException("Unexpected schema name " + schema);
        }
        try (Connection c = dataSource.getConnection()) {
            // Extensions belong in public (changelogs name public.gin_trgm_ops); a changelog creating one with this
            // schema first on the search path would put it here instead.
            try (Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery("select 1 from pg_extension where extname = 'pg_trgm'")) {
                if (!rs.next()) {
                    st.execute("create extension if not exists pg_trgm schema public");
                }
            }
            try (PreparedStatement ps = c.prepareStatement("select 1 from pg_namespace where nspname = ?")) {
                ps.setString(1, schema);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return;
                    }
                }
            }
            try (Statement st = c.createStatement()) {
                st.execute("create schema if not exists \"" + schema + "\"");
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Schema " + schema + " does not exist in this database and could not be created: " + ex.getMessage()
                    + " (create it with infra/postgres/init/01-create-platform-database.sh)", ex);
        }
    }
}
