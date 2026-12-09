package com.multivendor.marketplace.gateway;

import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.error.CommonErrorCode;
import com.multivendor.marketplace.shared.kernel.tenant.TenantContext;
import com.multivendor.marketplace.shared.kernel.tenant.TenantDirectoryClient;
import com.multivendor.marketplace.shared.kernel.tenant.TenantDirectoryClient.ResolvedTenant;
import com.multivendor.marketplace.shared.kernel.tenant.TenantErrorCode;
import com.multivendor.marketplace.shared.kernel.web.ApiResponseWriter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Decides which marketplace an API request is for and tells the services in {@code X-Tenant-Id}; nothing a
 * client sends in that header ever reaches them.
 *
 * <ol>
 *   <li>{@code X-Tenant: <slug>} from the client (the Next.js server knows its marketplace), or
 *       {@code X-Tenant: platform} for the super-admin console;</li>
 *   <li>otherwise the request's host name, when a marketplace has verified it as its own domain;</li>
 *   <li>otherwise no marketplace: services answer that one is needed, except for public platform pages.</li>
 * </ol>
 * An unknown slug is refused with 404. Answers are cached for a short time, unknown ones for less; if
 * tenant-service cannot be reached, a cached answer is used even when it has expired.
 */
public class TenantResolutionFilter extends OncePerRequestFilter {

    public static final String CLIENT_HEADER = "X-Tenant";
    private static final Logger log = LoggerFactory.getLogger(TenantResolutionFilter.class);
    private static final Pattern SLUG = Pattern.compile("^[a-z0-9](?:[a-z0-9-]{0,38}[a-z0-9])?$");
    private static final Pattern HOST = Pattern.compile("^[a-z0-9.-]{1,253}$");
    private static final int MAX_CACHED = 10_000;

    private final TenantDirectoryClient directory;
    private final ApiResponseWriter writer;
    private final Clock clock;
    private final long ttlMillis;
    private final long negativeTtlMillis;
    private final ConcurrentHashMap<String, Cached> cache = new ConcurrentHashMap<>();

    private record Cached(String tenantId, long expiresAt) {
    }

    public TenantResolutionFilter(TenantDirectoryClient directory, ApiResponseWriter writer, Clock clock, Duration ttl) {
        this.directory = directory;
        this.writer = writer;
        this.clock = clock;
        this.ttlMillis = ttl.toMillis();
        this.negativeTtlMillis = Math.max(1, ttl.toMillis() / 4);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String slug = trimToNull(request.getHeader(CLIENT_HEADER));
        String tenantId;
        try {
            if (slug != null) {
                slug = slug.toLowerCase(Locale.ROOT);
                if (TenantContext.PLATFORM.equals(slug)) {
                    tenantId = TenantContext.PLATFORM;
                } else if (!SLUG.matcher(slug).matches() || (tenantId = lookup("slug:" + slug, slug, null)) == null) {
                    writer.writeError(response, TenantErrorCode.TENANT_NOT_FOUND, TenantErrorCode.TENANT_NOT_FOUND.defaultMessage());
                    return;
                }
            } else {
                String host = request.getServerName() == null ? "" : request.getServerName().toLowerCase(Locale.ROOT);
                tenantId = HOST.matcher(host).matches() && host.contains(".") ? lookup("host:" + host, null, host) : null;
            }
        } catch (DirectoryUnavailable ex) {
            writer.writeError(response, CommonErrorCode.SERVICE_UNAVAILABLE, CommonErrorCode.SERVICE_UNAVAILABLE.defaultMessage());
            return;
        }
        chain.doFilter(new TenantRequest(request, tenantId), response);
    }

    /** @return the tenant id, or null when no marketplace has that slug or host */
    private String lookup(String key, String slug, String host) {
        long now = clock.millis();
        Cached cached = cache.get(key);
        if (cached != null && cached.expiresAt() > now) {
            return cached.tenantId();
        }
        try {
            ResolvedTenant tenant = directory.resolve(slug, host).data();
            remember(key, new Cached(tenant == null ? null : tenant.tenantId().toString(), now + ttlMillis));
            return tenant == null ? null : tenant.tenantId().toString();
        } catch (BusinessException ex) {
            if (ex.getErrorCode() == TenantErrorCode.TENANT_NOT_FOUND || "TENANT_NOT_FOUND".equals(ex.getErrorCode().code())) {
                remember(key, new Cached(null, now + negativeTtlMillis));
                return null;
            }
            return stale(key, cached, ex);
        } catch (RuntimeException ex) {
            return stale(key, cached, ex);
        }
    }

    private String stale(String key, Cached cached, RuntimeException cause) {
        if (cached != null) {
            log.warn("tenant-service unavailable; using the expired answer for {}", key);
            return cached.tenantId();
        }
        log.warn("tenant-service unavailable and {} is not cached", key, cause);
        throw new DirectoryUnavailable();
    }

    private void remember(String key, Cached value) {
        if (cache.size() >= MAX_CACHED) {
            cache.clear();
        }
        cache.put(key, value);
    }

    private static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static final class DirectoryUnavailable extends RuntimeException {
        DirectoryUnavailable() {
            super(null, null, false, false);
        }
    }

    /** The client's request with {@code X-Tenant-Id} replaced by the resolved marketplace (or removed). */
    private static final class TenantRequest extends HttpServletRequestWrapper {

        private final String tenantId;

        TenantRequest(HttpServletRequest request, String tenantId) {
            super(request);
            this.tenantId = tenantId;
        }

        private static boolean isTenantHeader(String name) {
            return TenantContext.HEADER.equalsIgnoreCase(name);
        }

        @Override
        public String getHeader(String name) {
            return isTenantHeader(name) ? tenantId : super.getHeader(name);
        }

        @Override
        public Enumeration<String> getHeaders(String name) {
            if (isTenantHeader(name)) {
                return tenantId == null ? Collections.emptyEnumeration() : Collections.enumeration(List.of(tenantId));
            }
            return super.getHeaders(name);
        }

        @Override
        public Enumeration<String> getHeaderNames() {
            List<String> names = new ArrayList<>();
            for (Enumeration<String> e = super.getHeaderNames(); e.hasMoreElements(); ) {
                String name = e.nextElement();
                if (!isTenantHeader(name)) {
                    names.add(name);
                }
            }
            if (tenantId != null) {
                names.add(TenantContext.HEADER);
            }
            return Collections.enumeration(names);
        }
    }
}
