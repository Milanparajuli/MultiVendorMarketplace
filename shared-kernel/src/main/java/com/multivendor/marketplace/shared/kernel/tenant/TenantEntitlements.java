package com.multivendor.marketplace.shared.kernel.tenant;

import com.multivendor.marketplace.shared.kernel.client.InternalResponses;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.error.CommonErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Each tenant's {@link Entitlements}, kept in memory so that checking a feature costs a map lookup, not a call.
 * Loaded from tenant-service on first use; dropped when tenant-service announces a change
 * ({@code tenant.entitlements-changed}) and reloaded at the latest after {@code maxAge}. If tenant-service
 * cannot be reached (an error answer or no answer at all), the last snapshot is used for at most another
 * {@code maxAge}; after that, or for a tenant never seen before, the request fails with 503. Keeping
 * tenant-service up is the deployment's job (several instances, health checks, rollback).
 */
public class TenantEntitlements {

    private static final Logger log = LoggerFactory.getLogger(TenantEntitlements.class);

    private final TenantDirectoryClient directory;
    private final Duration maxAge;
    private final Clock clock;
    private final Map<UUID, Cached> cache = new ConcurrentHashMap<>();

    public TenantEntitlements(TenantDirectoryClient directory, Duration maxAge, Clock clock) {
        this.directory = directory;
        this.maxAge = maxAge;
        this.clock = clock;
    }

    public Entitlements of(UUID tenantId) {
        Instant now = clock.instant();
        Cached cached = cache.get(tenantId);
        if (cached != null && cached.loadedAt().plus(maxAge).isAfter(now)) {
            return cached.entitlements();
        }
        try {
            Entitlements fresh = InternalResponses.data(directory.entitlements(tenantId));
            cache.merge(tenantId, new Cached(fresh, now),
                    (old, neu) -> old.entitlements().version() > neu.entitlements().version() ? new Cached(old.entitlements(), now) : neu);
            return cache.get(tenantId).entitlements();
        } catch (BusinessException ex) {
            if (ex.getErrorCode().httpStatus().value() == 404) {
                cache.remove(tenantId);
                throw new BusinessException(TenantErrorCode.TENANT_NOT_FOUND);
            }
            return stale(tenantId, cached, now);
        } catch (RuntimeException ex) {
            // No answer at all (connection refused, timeout): the same rule as an error answer.
            return stale(tenantId, cached, now);
        }
    }

    /** The last snapshot while it is less than twice {@code maxAge} old; never older (a suspension must not wait forever). */
    private Entitlements stale(UUID tenantId, Cached cached, Instant now) {
        if (cached != null && cached.loadedAt().plus(maxAge.multipliedBy(2)).isAfter(now)) {
            log.warn("tenant-service unavailable; using entitlements of tenant {} from {}", tenantId, cached.loadedAt());
            return cached.entitlements();
        }
        throw new BusinessException(CommonErrorCode.SERVICE_UNAVAILABLE);
    }

    /** Unrestricted: the platform level (super-admins) has no plan. */
    private static final Entitlements PLATFORM = new Entitlements(null, TenantContext.PLATFORM, "Platform", TenantStatus.ACTIVE, 0,
            java.util.EnumSet.allOf(Feature.class), java.util.Map.of());

    /** The current tenant's entitlements; at the platform level every feature without limits. */
    public Entitlements current() {
        return TenantContext.isPlatform() ? PLATFORM : of(TenantContext.requireTenantId());
    }

    public boolean has(Feature feature) {
        return current().has(feature);
    }

    /** The current marketplace's value of a business rule (the default at the platform level). */
    public String setting(Setting setting) {
        return current().setting(setting);
    }

    public java.time.Duration duration(Setting setting) {
        return current().duration(setting);
    }

    public java.math.BigDecimal money(Setting setting) {
        return current().money(setting);
    }

    /** Fails with 403 FEATURE_NOT_IN_PLAN unless the current tenant's plan includes {@code feature}. */
    public void require(Feature feature) {
        if (!has(feature)) {
            throw notInPlan(feature);
        }
    }

    /** The 403 for a feature the plan leaves out, naming it. */
    public static BusinessException notInPlan(Feature feature) {
        return new BusinessException(TenantErrorCode.FEATURE_NOT_IN_PLAN, feature.label()
                + " is not included in this marketplace's plan. Ask the platform administrator to add it.");
    }

    /** Forgets a tenant's snapshot older than {@code version}; the next use reloads it. */
    public void changed(UUID tenantId, long version) {
        cache.computeIfPresent(tenantId, (id, c) -> c.entitlements().version() < version ? null : c);
    }

    private record Cached(Entitlements entitlements, Instant loadedAt) {
    }
}
