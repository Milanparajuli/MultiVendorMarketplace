package com.multivendor.marketplace.shared.persistence.tenant;

/**
 * Where one marketplace's database is and the login every service uses for it (one login per marketplace, owner of
 * that database only). {@code version} goes up each time the password is changed.
 *
 * <p>{@code jdbcUrl} is for requests: through the connection pooler (PgBouncer, transaction mode) when there is one.
 * {@code directJdbcUrl} goes straight to PostgreSQL, for work that needs one session throughout (migrations take a
 * session advisory lock): the same URL when there is no pooler.
 */
public record MarketplaceRoute(String jdbcUrl, String database, String username, String password, int version, String directJdbcUrl) {

    public MarketplaceRoute {
        if (directJdbcUrl == null || directJdbcUrl.isBlank()) {
            directJdbcUrl = jdbcUrl;
        }
    }

    /** A route without a pooler: requests and migrations use the same URL. */
    public MarketplaceRoute(String jdbcUrl, String database, String username, String password, int version) {
        this(jdbcUrl, database, username, password, version, jdbcUrl);
    }

    /** True when requests go through the pooler. */
    public boolean pooled() {
        return !jdbcUrl.equals(directJdbcUrl);
    }

    @Override
    public String toString() {
        return "MarketplaceRoute[jdbcUrl=" + jdbcUrl + ", directJdbcUrl=" + directJdbcUrl + ", database=" + database
                + ", username=" + username + ", version=" + version + "]";
    }
}
