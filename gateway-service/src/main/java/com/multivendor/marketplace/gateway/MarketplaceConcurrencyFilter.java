package com.multivendor.marketplace.gateway;

import com.multivendor.marketplace.shared.kernel.error.CommonErrorCode;
import com.multivendor.marketplace.shared.kernel.web.ApiResponseWriter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;

/**
 * At most {@code limit} requests of one marketplace in flight at once through this gateway instance; beyond that,
 * 429 with {@code Retry-After} for that marketplace only. One marketplace's flash sale then cannot take every
 * service's threads and database connections from the others (docs/architecture/connection-pooling-context.md).
 * Runs after {@link TenantResolutionFilter}, so it counts the marketplace the gateway resolved, never a client header.
 */
public class MarketplaceConcurrencyFilter extends OncePerRequestFilter {

    static final String TENANT_HEADER = "X-Tenant-Id";

    private final int limit;
    private final ApiResponseWriter writer;
    private final ConcurrentHashMap<String, Semaphore> inFlight = new ConcurrentHashMap<>();

    public MarketplaceConcurrencyFilter(int limit, ApiResponseWriter writer) {
        this.limit = limit;
        this.writer = writer;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String tenant = request.getHeader(TENANT_HEADER);
        if (tenant == null || tenant.isBlank()) {
            chain.doFilter(request, response);
            return;
        }
        Semaphore permits = inFlight.computeIfAbsent(tenant, t -> new Semaphore(limit));
        if (!permits.tryAcquire()) {
            response.setHeader("Retry-After", "1");
            writer.writeError(response, CommonErrorCode.TOO_MANY_REQUESTS,
                    "This marketplace is very busy right now. Please try again in a moment.");
            return;
        }
        try {
            chain.doFilter(request, response);
        } finally {
            permits.release();
        }
    }

    /** Requests of the marketplace in flight now (for tests and metrics). */
    int inFlight(String tenant) {
        Semaphore permits = inFlight.get(tenant);
        return permits == null ? 0 : limit - permits.availablePermits();
    }
}
