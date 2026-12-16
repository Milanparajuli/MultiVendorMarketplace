package com.multivendor.marketplace.shared.persistence.tenant;

/**
 * Where one marketplace's database is and the login every service uses for it (one login per marketplace, owner of
 * that database only). {@code version} goes up each time the password is changed.
 */
public record MarketplaceRoute(String jdbcUrl, String database, String username, String password, int version) {

    @Override
    public String toString() {
        return "MarketplaceRoute[jdbcUrl=" + jdbcUrl + ", database=" + database + ", username=" + username + ", version=" + version + "]";
    }
}
