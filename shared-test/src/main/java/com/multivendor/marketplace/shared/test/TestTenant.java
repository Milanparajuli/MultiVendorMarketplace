package com.multivendor.marketplace.shared.test;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.tenant.Entitlements;
import com.multivendor.marketplace.shared.kernel.tenant.Feature;
import com.multivendor.marketplace.shared.kernel.tenant.Quota;
import com.multivendor.marketplace.shared.kernel.tenant.Setting;
import com.multivendor.marketplace.shared.kernel.tenant.TenantDirectoryClient;
import com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements;
import com.multivendor.marketplace.shared.kernel.tenant.TenantStatus;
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
 * limits and default settings until a test says otherwise ({@link #without}, {@link #limit}, {@link #setting},
 * {@link #status}); {@link #reset} restores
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

    private record State(Set<Feature> features, Map<Quota, Long> limits, Map<Setting, String> settings, TenantStatus status, long version) {
    }

    private State state(UUID tenant) {
        return states.computeIfAbsent(tenant, id -> new State(EnumSet.allOf(Feature.class), Map.of(), Map.of(), TenantStatus.ACTIVE, 1));
    }

    /** The test marketplace's plan lacks these features. */
    public TestTenant without(Feature... features) {
        return change(ID, s -> {
            Set<Feature> on = EnumSet.copyOf(s.features());
            for (Feature f : features) {
                on.remove(f);
            }
            return new State(on, s.limits(), s.settings(), s.status(), 0);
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
            return new State(s.features(), limits, s.settings(), s.status(), 0);
        });
    }

    /** The test marketplace's own value of a business rule (checked like the super-admin's); null: the default. */
    public TestTenant setting(Setting setting, String value) {
        return change(ID, s -> {
            Map<Setting, String> settings = new EnumMap<>(Setting.class);
            settings.putAll(s.settings());
            if (value == null) {
                settings.remove(setting);
            } else {
                settings.put(setting, setting.normalize(value));
            }
            return new State(s.features(), s.limits(), settings, s.status(), 0);
        });
    }

    public TestTenant status(UUID tenant, TenantStatus status) {
        return change(tenant, s -> new State(s.features(), s.limits(), s.settings(), status, 0));
    }

    /** Every marketplace back to ACTIVE with every feature, no limits and default settings. */
    public void reset() {
        for (UUID tenant : Set.copyOf(states.keySet())) {
            change(tenant, s -> new State(EnumSet.allOf(Feature.class), Map.of(), Map.of(), TenantStatus.ACTIVE, 0));
        }
    }

    private TestTenant change(UUID tenant, java.util.function.UnaryOperator<State> update) {
        long version = versions.incrementAndGet();
        State next = update.apply(state(tenant));
        states.put(tenant, new State(next.features(), next.limits(), next.settings(), next.status(), version));
        cache.ifAvailable(c -> c.changed(tenant, version));
        return this;
    }

    @Override
    public ApiResponse<Entitlements> entitlements(UUID tenantId) {
        State s = state(tenantId);
        return ApiResponse.ok(new Entitlements(tenantId, "test-" + tenantId.toString().substring(0, 8), "Test marketplace", s.status(),
                s.version(), s.features(), s.limits(), s.settings()), "Entitlements loaded.");
    }

    @Override
    public ApiResponse<ResolvedTenant> resolve(String slug, String host) {
        return ApiResponse.ok(new ResolvedTenant(ID, "test", "Test marketplace", state(ID).status()), "Marketplace resolved.");
    }

    /** Only the test marketplace, open (its schema exists, so the catch-up has nothing to do). */
    @Override
    public ApiResponse<java.util.List<MarketplaceEntry>> list() {
        return ApiResponse.ok(java.util.List.of(new MarketplaceEntry(ID, "test-marketplace",
                com.multivendor.marketplace.shared.kernel.tenant.TenantStatus.ACTIVE)), "Marketplaces loaded.");
    }

    @Override
    public ApiResponse<Void> ready(UUID tenantId, String service) {
        return ApiResponse.ok("Readiness recorded.");
    }

    /** Tests reach the test marketplace's database with the service's own (superuser) login: see DerivedRoutes. */
    @Override
    public ApiResponse<DatabaseRoute> database(UUID tenantId, DatabaseRouteRequest body) {
        throw new UnsupportedOperationException("Tests use derived database routes");
    }
}
