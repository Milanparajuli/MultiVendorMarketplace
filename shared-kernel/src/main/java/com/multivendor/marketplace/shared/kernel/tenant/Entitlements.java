package com.multivendor.marketplace.shared.kernel.tenant;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.ZoneId;
import java.util.EnumMap;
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
 * @param settings business rules that differ from the default; read them with {@link #setting} and friends
 */
public record Entitlements(UUID tenantId, String slug, String name, TenantStatus status, long version,
                           Set<Feature> features, Map<Quota, Long> limits, Map<Setting, String> settings) {

    public Entitlements {
        features = features.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(features));
        limits = Map.copyOf(limits);
        settings = settings == null ? Map.of() : Map.copyOf(settings);
    }

    /** Every setting at its default. */
    public Entitlements(UUID tenantId, String slug, String name, TenantStatus status, long version,
                        Set<Feature> features, Map<Quota, Long> limits) {
        this(tenantId, slug, name, status, version, features, limits, Map.of());
    }

    /** The marketplace's value, or the default. */
    public String setting(Setting setting) {
        String value = settings.get(setting);
        return value == null ? setting.defaultValue() : value;
    }

    public Duration duration(Setting setting) {
        return Duration.parse(setting(setting));
    }

    public BigDecimal money(Setting setting) {
        return new BigDecimal(setting(setting)).setScale(2);
    }

    public int integer(Setting setting) {
        return Integer.parseInt(setting(setting));
    }

    /**
     * The commission range the super-admin allows this marketplace, in basis points. Each bound is a separate
     * setting, so a minimum above the maximum is read with the two swapped rather than refused.
     */
    public int[] commissionBounds() {
        int a = integer(Setting.COMMISSION_MIN_BPS);
        int b = integer(Setting.COMMISSION_MAX_BPS);
        return new int[] {Math.min(a, b), Math.max(a, b)};
    }

    public ZoneId zone() {
        return ZoneId.of(setting(Setting.TIME_ZONE));
    }

    /** Every setting with its effective value, for display. */
    public Map<Setting, String> allSettings() {
        Map<Setting, String> all = new EnumMap<>(Setting.class);
        for (Setting s : Setting.values()) {
            all.put(s, setting(s));
        }
        return all;
    }

    public boolean has(Feature feature) {
        return features.contains(feature);
    }

    /** The limit, or null when unlimited. */
    public Long limit(Quota quota) {
        return limits.get(quota);
    }
}
