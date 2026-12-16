package com.multivendor.marketplace.shared.persistence.tenant;

import com.multivendor.marketplace.shared.kernel.tenant.TenantContext;
import com.zaxxer.hikari.HikariDataSource;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Optional;

/**
 * Tests only: the database is named after the tenant id and reached with the service's own login (a superuser in
 * Testcontainers), so a test marketplace needs no tenant-service. Running services use {@link TenantServiceRoutes}.
 */
public class DerivedRoutes implements MarketplaceRoutes {

    private final HikariDataSource base;

    public DerivedRoutes(HikariDataSource base) {
        this.base = base;
    }

    /** The tenant id without dashes, e.g. {@code mvm_t_01a27da3…}. */
    public static String databaseOf(String tenantKey) {
        String key = TenantContext.normalize(tenantKey);
        if (TenantContext.PLATFORM.equals(key)) {
            throw new IllegalArgumentException("The platform has no marketplace database");
        }
        return MarketplaceDatabases.PREFIX + key.replace("-", "");
    }

    @Override
    public Optional<MarketplaceRoute> find(String tenantKey) {
        String db = databaseOf(tenantKey);
        try (Connection c = base.getConnection(); var st = c.prepareStatement("select 1 from pg_database where datname = ?")) {
            st.setString(1, db);
            try (var rs = st.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Could not look up the marketplace's database", ex);
        }
        return Optional.of(new MarketplaceRoute(MarketplaceDatabases.urlFor(base.getJdbcUrl(), db), db, base.getUsername(), base.getPassword(), 1));
    }

    @Override
    public Optional<MarketplaceRoute> refresh(String tenantKey) {
        return find(tenantKey);
    }

    @Override
    public boolean derived() {
        return true;
    }
}
