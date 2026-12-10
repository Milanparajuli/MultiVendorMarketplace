package com.multivendor.marketplace.shared.kernel.web;

import org.slf4j.MDC;

import java.util.UUID;
import java.util.regex.Pattern;

/** Holds the request correlation id in the logging context (MDC) for the current thread. */
public final class TraceContext {

    public static final String HEADER = "X-Request-Id";
    public static final String MDC_KEY = "traceId";

    /** Accepted incoming ids: short, plain characters only, so they cannot inject into logs or headers. */
    private static final Pattern SAFE_ID = Pattern.compile("^[A-Za-z0-9._-]{8,64}$");

    private TraceContext() {
    }

    public static String currentTraceId() {
        return MDC.get(MDC_KEY);
    }

    /** Returns the incoming id if it is safe, otherwise a fresh one. */
    public static String sanitizeOrGenerate(String incoming) {
        if (incoming != null && SAFE_ID.matcher(incoming).matches()) {
            return incoming;
        }
        return UUID.randomUUID().toString();
    }
}
