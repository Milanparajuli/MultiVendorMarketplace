package com.multivendor.marketplace.common.test;

import com.multivendor.marketplace.common.api.ApiResponse;
import com.multivendor.marketplace.common.tenant.Entitlements;
import com.multivendor.marketplace.common.tenant.Feature;
import com.multivendor.marketplace.common.tenant.Quota;
import com.multivendor.marketplace.common.tenant.TenantDirectoryClient;
import com.multivendor.marketplace.common.tenant.TenantEntitlements;
import com.multivendor.marketplace.common.tenant.TenantStatus;
import org.springframework.beans.factory.ObjectProvider;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Stands in for tenant-service in a service's tests. Every marketplace is ACTIVE with every feature and no
 * limits until a test says otherwise ({@link #without}, {@link #limit}, {@link #status}); {@link #reset} restores
 * that. Changes reach the service's entitlement cache the way a change event would.
 */
public class TestTenant implements TenantDirectoryClient {

    /** The marketplace tests run in: its schema exists, the test thread and MockMvc requests use it. */
    public static final UUID ID = UUID.fromString("01938000-0000-7000-8000-0000000000aa");
    public static final String KEY = ID.toString();

    private final ObjectProvider<TenantEntitlements> cache;
    private final Map<UUID, State> states = new ConcurrentHashMap<>();
    private final AtomicLong versions = new AtomicLong(1);

    public TestTenant(ObjectProvider<TenantEntitlements> cache) {
        this.cache = cache;
    }

    private record State(Set<Feature> features, Map<Quota, Long> limits, TenantStatus status, long version) {
    }

    private State state(UUID tenant) {
        return states.computeIfAbsent(tenant, id -> new State(EnumSet.allOf(Feature.class), Map.of(), TenantStatus.ACTIVE, 1));
    }

    /** The test marketplace's plan lacks these features. */
    public TestTenant without(Feature... features) {
        return change(ID, s -> {
            Set<Feature> on = EnumSet.copyOf(s.features());
            for (Feature f : features) {
                on.remove(f);
            }
            return new State(on, s.limits(), s.status(), 0);
        });
    }

    /** @param limit null: unlimited */
    public TestTenant limit(Quota quota, Long limit) {
        return change(ID, s -> {
            Map<Quota, Long> limits = new EnumMap<>(Quota.class);
            limits.putAll(s.limits());
            if (limit == null) {
                limits.remove(quota);
            } else {
                limits.put(quota, limit);
            }
            return new State(s.features(), limits, s.status(), 0);
        });
    }

    public TestTenant status(UUID tenant, TenantStatus status) {
        return change(tenant, s -> new State(s.features(), s.limits(), status, 0));
    }

    /** Every marketplace back to ACTIVE with every feature and no limits. */
    public void reset() {
        for (UUID tenant : Set.copyOf(states.keySet())) {
            change(tenant, s -> new State(EnumSet.allOf(Feature.class), Map.of(), TenantStatus.ACTIVE, 0));
        }
    }

    private TestTenant change(UUID tenant, java.util.function.UnaryOperator<State> update) {
        long version = versions.incrementAndGet();
        State next = update.apply(state(tenant));
        states.put(tenant, new State(next.features(), next.limits(), next.status(), version));
        cache.ifAvailable(c -> c.changed(tenant, version));
        return this;
    }

    @Override
    public ApiResponse<Entitlements> entitlements(UUID tenantId) {
        State s = state(tenantId);
        return ApiResponse.ok(new Entitlements(tenantId, "test-" + tenantId.toString().substring(0, 8), "Test marketplace", s.status(),
                s.version(), s.features(), s.limits()), "Entitlements loaded.");
    }

    @Override
    public ApiResponse<ResolvedTenant> resolve(String slug, String host) {
        return ApiResponse.ok(new ResolvedTenant(ID, "test", "Test marketplace", state(ID).status()), "Marketplace resolved.");
    }

    @Override
    public ApiResponse<Void> ready(UUID tenantId, String service) {
        return ApiResponse.ok("Readiness recorded.");
    }
}
