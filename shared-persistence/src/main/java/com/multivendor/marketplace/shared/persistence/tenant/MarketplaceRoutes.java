package com.multivendor.marketplace.shared.persistence.tenant;

import java.util.Optional;

/** Looks up {@link MarketplaceRoute}s. Empty: the marketplace has no database yet (or does not exist). */
public interface MarketplaceRoutes {

    /** The route, possibly from a short-lived copy. */
    Optional<MarketplaceRoute> find(String tenantKey);

    /** The route as it is now (after a password change, or a refused sign-in). */
    Optional<MarketplaceRoute> refresh(String tenantKey);

    /** True when routes are worked out locally and the service may create the database itself (tests only). */
    default boolean derived() {
        return false;
    }
}
