package com.multivendor.marketplace.tenant.tenant;

import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.tenant.Entitlements;
import com.multivendor.marketplace.shared.kernel.tenant.Feature;
import com.multivendor.marketplace.shared.kernel.tenant.Quota;
import com.multivendor.marketplace.shared.kernel.tenant.Setting;
import com.multivendor.marketplace.shared.kernel.tenant.TenantDirectoryClient.ResolvedTenant;
import com.multivendor.marketplace.shared.kernel.tenant.TenantErrorCode;
import com.multivendor.marketplace.tenant.plan.PlanService;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** What a marketplace may do right now, and which marketplace a slug or domain belongs to. */
@Service
public class TenantDirectory {

    private final TenantRepository tenants;
    private final PlanService plans;
    private final JdbcClient jdbc;
    private final Clock clock;

    public TenantDirectory(TenantRepository tenants, PlanService plans, JdbcClient jdbc, Clock clock) {
        this.tenants = tenants;
        this.plans = plans;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Entitlements entitlements(UUID tenantId) {
        Tenant tenant = tenants.findById(tenantId).orElseThrow(() -> new BusinessException(TenantErrorCode.TENANT_NOT_FOUND));
        return effective(tenant);
    }

    /**
     * The plan, then the unexpired overrides (features, limits and settings). A feature whose parent is off is not effective: switching off
     * PAYMENTS switches off every payment method with it.
     */
    public Entitlements effective(Tenant tenant) {
        Instant now = clock.instant();
        Set<Feature> features = plans.features(tenant.getPlanId());
        Map<Quota, Long> limits = new EnumMap<>(Quota.class);
        limits.putAll(plans.limits(tenant.getPlanId()));
        jdbc.sql("""
                        select feature, enabled from tenant_feature_overrides
                        where tenant_id = :id and (expires_at is null or expires_at > :now)
                        """)
                .param("id", tenant.getId()).param("now", Timestamp.from(now))
                .query((rs, n) -> Map.entry(Feature.valueOf(rs.getString(1)), rs.getBoolean(2))).list()
                .forEach(o -> {
                    if (o.getValue()) {
                        features.add(o.getKey());
                    } else {
                        features.remove(o.getKey());
                    }
                });
        jdbc.sql("""
                        select quota, limit_value from tenant_limit_overrides
                        where tenant_id = :id and (expires_at is null or expires_at > :now)
                        """)
                .param("id", tenant.getId()).param("now", Timestamp.from(now))
                .query((rs, n) -> new Object[]{Quota.valueOf(rs.getString(1)), rs.getObject(2) == null ? null : rs.getLong(2)}).list()
                .forEach(o -> {
                    if (o[1] == null) {
                        limits.remove((Quota) o[0]);
                    } else {
                        limits.put((Quota) o[0], (Long) o[1]);
                    }
                });
        Map<Setting, String> settings = new EnumMap<>(Setting.class);
        settings.putAll(plans.settings(tenant.getPlanId()));
        jdbc.sql("""
                        select setting, value from tenant_setting_overrides
                        where tenant_id = :id and (expires_at is null or expires_at > :now)
                        """)
                .param("id", tenant.getId()).param("now", Timestamp.from(now))
                .query((rs, n) -> Map.entry(rs.getString(1), rs.getString(2))).list()
                .forEach(o -> {
                    try {
                        settings.put(Setting.valueOf(o.getKey()), o.getValue());
                    } catch (IllegalArgumentException ignored) {
                        // a setting since removed from the release
                    }
                });
        Set<Feature> effective = EnumSet.noneOf(Feature.class);
        for (Feature feature : features) {
            if (enabled(feature, features)) {
                effective.add(feature);
            }
        }
        return new Entitlements(tenant.getId(), tenant.getSlug(), tenant.getName(), tenant.getStatus(),
                tenant.getEntitlementsVersion(), effective, limits, settings);
    }

    private static boolean enabled(Feature feature, Set<Feature> on) {
        for (Feature f = feature; f != null; f = f.requires()) {
            if (!on.contains(f)) {
                return false;
            }
        }
        return true;
    }

    /** By slug, or by a verified custom domain. */
    @Transactional(readOnly = true)
    public ResolvedTenant resolve(String slug, String host) {
        Tenant tenant;
        if (slug != null && !slug.isBlank()) {
            tenant = tenants.findBySlug(slug.trim().toLowerCase(Locale.ROOT)).orElse(null);
        } else if (host != null && !host.isBlank()) {
            tenant = jdbc.sql("select tenant_id from tenant_domains where host = :host and verified_at is not null")
                    .param("host", host.trim().toLowerCase(Locale.ROOT)).query(UUID.class).optional()
                    .flatMap(tenants::findById).orElse(null);
        } else {
            tenant = null;
        }
        if (tenant == null) {
            throw new BusinessException(TenantErrorCode.TENANT_NOT_FOUND);
        }
        return new ResolvedTenant(tenant.getId(), tenant.getSlug(), tenant.getName(), tenant.getStatus());
    }
}
