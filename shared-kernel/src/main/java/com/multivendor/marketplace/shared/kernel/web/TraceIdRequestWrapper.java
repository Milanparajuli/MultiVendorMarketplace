package com.multivendor.marketplace.shared.kernel.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;

import java.util.Collections;
import java.util.Enumeration;

/** Exposes the sanitized correlation id as the request's {@code X-Request-Id}, so proxies forward the safe value. */
class TraceIdRequestWrapper extends HttpServletRequestWrapper {

    private final String traceId;

    TraceIdRequestWrapper(HttpServletRequest request, String traceId) {
        super(request);
        this.traceId = traceId;
    }

    @Override
    public String getHeader(String name) {
        return TraceContext.HEADER.equalsIgnoreCase(name) ? traceId : super.getHeader(name);
    }

    @Override
    public Enumeration<String> getHeaders(String name) {
        return TraceContext.HEADER.equalsIgnoreCase(name)
                ? Collections.enumeration(java.util.List.of(traceId))
                : super.getHeaders(name);
    }

    @Override
    public Enumeration<String> getHeaderNames() {
        java.util.List<String> names = Collections.list(super.getHeaderNames());
        if (names.stream().noneMatch(TraceContext.HEADER::equalsIgnoreCase)) {
            names.add(TraceContext.HEADER);
        }
        return Collections.enumeration(names);
    }
}
