package com.multivendor.marketplace.shared.kernel.tenant;

import com.multivendor.marketplace.shared.kernel.error.BusinessException;

import java.util.Locale;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * The marketplace (tenant) the current work belongs to: a tenant id, or {@link #PLATFORM} for the super-admin
 * level. Set by {@link TenantFilter} for requests, by the inbox for events and by {@link #run}/{@link #call} for
 * jobs. Data access in a database-per-marketplace service uses it to pick the schema; without it no tenant data is
 * reachable.
 */
public final class TenantContext {

    /** The level above all marketplaces, where super-admins work. Not a tenant. */
    public static final String PLATFORM = "platform";
    /** Request header carrying the resolved tenant id between the gateway and services, and between services. */
    public static final String HEADER = "X-Tenant-Id";
    /** Token claim carrying the user's tenant id (or {@link #PLATFORM}). */
    public static final String CLAIM = "tid";

    private static final Pattern UUID_PATTERN = Pattern.compile("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$");
    private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();

    private TenantContext() {
    }

    /** The current tenant key (a tenant id or {@link #PLATFORM}), or null. */
    public static String current() {
        return CURRENT.get();
    }

    /** The current tenant's id; fails if there is none or the work is at platform level. */
    public static UUID requireTenantId() {
        String key = CURRENT.get();
        if (key == null || PLATFORM.equals(key)) {
            throw new BusinessException(TenantErrorCode.TENANT_NOT_FOUND);
        }
        return UUID.fromString(key);
    }

    public static boolean isPlatform() {
        return PLATFORM.equals(CURRENT.get());
    }

    /** Runs {@code work} for {@code tenantKey}, then restores whatever was current before. */
    public static void run(String tenantKey, Runnable work) {
        call(tenantKey, () -> {
            work.run();
            return null;
        });
    }

    public static <T> T call(String tenantKey, Supplier<T> work) {
        String previous = CURRENT.get();
        set(tenantKey == null ? null : normalize(tenantKey));
        try {
            return work.get();
        } finally {
            set(previous);
        }
    }

    /**
     * Makes {@code tenantKey} current until the returned scope is closed, then restores the previous one. For
     * frameworks and tests that cannot wrap the work in {@link #run}.
     */
    public static Scope open(String tenantKey) {
        String previous = CURRENT.get();
        set(normalize(tenantKey));
        return () -> set(previous);
    }

    /** A {@link #open} scope; closing it never throws. */
    public interface Scope extends AutoCloseable {
        @Override
        void close();
    }

    static void set(String key) {
        if (key == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(key);
        }
    }

    /**
     * A canonical tenant key: a lower-case UUID or {@link #PLATFORM}.
     *
     * @throws IllegalArgumentException for anything else, so a key can safely become a schema name
     */
    public static String normalize(String raw) {
        String key = raw.trim().toLowerCase(Locale.ROOT);
        if (PLATFORM.equals(key) || UUID_PATTERN.matcher(key).matches()) {
            return key;
        }
        throw new IllegalArgumentException("Not a tenant key");
    }

    /** The database schema holding a tenant's data: {@code t_<id without dashes>}, or {@code platform}. */
    public static String schemaOf(String tenantKey) {
        String key = normalize(tenantKey);
        return PLATFORM.equals(key) ? PLATFORM : "t_" + key.replace("-", "");
    }
}
