package com.multivendor.marketplace.shared.kernel.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Gives every request a correlation id: reuses a safe incoming {@code X-Request-Id} (set by the gateway)
 * or creates one, puts it in the logging context and echoes it in the response.
 */
public class TraceIdFilter extends OncePerRequestFilter {

    private static final String TRACE_ATTRIBUTE = TraceIdFilter.class.getName() + ".traceId";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        // On an error dispatch the request keeps its attributes: reuse the id the logs already carry.
        String traceId = request.getAttribute(TRACE_ATTRIBUTE) instanceof String existing
                ? existing
                : TraceContext.sanitizeOrGenerate(request.getHeader(TraceContext.HEADER));
        request.setAttribute(TRACE_ATTRIBUTE, traceId);
        MDC.put(TraceContext.MDC_KEY, traceId);
        response.setHeader(TraceContext.HEADER, traceId);
        try {
            chain.doFilter(new TraceIdRequestWrapper(request, traceId), response);
        } finally {
            MDC.remove(TraceContext.MDC_KEY);
        }
    }

    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        // The error dispatch runs after the finally block above has cleared the MDC; restore the id for it.
        return false;
    }
}
