package com.multivendor.marketplace.gateway;

import com.multivendor.marketplace.shared.kernel.error.CommonErrorCode;
import com.multivendor.marketplace.shared.kernel.web.ApiResponseWriter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Limits credential endpoints ({@code POST /api/v1/auth/**}) per client IP with a fixed window, against password
 * guessing spread over many accounts (the auth service also locks individual accounts).
 *
 * <p>Counts are kept in this instance's memory. When the gateway runs as several instances, move the counters
 * to a shared store (e.g. Redis) so the limit applies across instances.
 */
public class AuthRateLimitFilter extends OncePerRequestFilter {

    private static final int MAX_TRACKED_CLIENTS = 100_000;

    private final int limit;
    private final long windowMillis;
    private final Clock clock;
    private final ApiResponseWriter writer;
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

    public AuthRateLimitFilter(int limit, Duration window, Clock clock, ApiResponseWriter writer) {
        this.limit = limit;
        this.windowMillis = window.toMillis();
        this.clock = clock;
        this.writer = writer;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !"POST".equals(request.getMethod()) || !request.getRequestURI().startsWith("/api/v1/auth/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long now = clock.millis();
        long windowStart = now - (now % windowMillis);
        if (windows.size() > MAX_TRACKED_CLIENTS) {
            windows.values().removeIf(w -> w.start < windowStart);
        }
        Window window = windows.compute(request.getRemoteAddr(),
                (ip, current) -> current == null || current.start != windowStart ? new Window(windowStart) : current);
        if (window.count.incrementAndGet() > limit) {
            long retryAfter = Math.max(1, (windowStart + windowMillis - now) / 1000);
            response.setHeader("Retry-After", Long.toString(retryAfter));
            writer.writeError(response, CommonErrorCode.TOO_MANY_REQUESTS, CommonErrorCode.TOO_MANY_REQUESTS.defaultMessage());
            return;
        }
        chain.doFilter(request, response);
    }

    private static final class Window {
        final long start;
        final AtomicInteger count = new AtomicInteger();

        Window(long start) {
            this.start = start;
        }
    }
}
