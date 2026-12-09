package com.multivendor.marketplace.common.tenant;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Everything a marketplace may do right now: its plan with the super-admin's overrides applied. Immutable;
 * {@code version} grows with every change so that a late update never replaces a newer one.
 *
 * @param features effective features (a feature whose parent is off is not listed)
 * @param limits   quota limits; a quota that is absent is unlimited
 */
public record Entitlements(UUID tenantId, String slug, String name, TenantStatus status, long version,
                           Set<Feature> features, Map<Quota, Long> limits) {

    public Entitlements {
        features = features.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(features));
        limits = Map.copyOf(limits);
    }

    public boolean has(Feature feature) {
        return features.contains(feature);
    }

    /** The limit, or null when unlimited. */
    public Long limit(Quota quota) {
        return limits.get(quota);
    }
}
