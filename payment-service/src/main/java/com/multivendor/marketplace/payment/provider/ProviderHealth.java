package com.multivendor.marketplace.payment.provider;

import com.multivendor.marketplace.payment.config.PaymentProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A circuit breaker per provider and environment. After {@code breaker-failures} transport failures in a row
 * the provider is not called for {@code breaker-open-for}; then one call is let through to test it. While a
 * provider is down, customers are offered the other one ({@code GET /api/v1/payments/methods}).
 *
 * <p>Only failures that say nothing about a marketplace's own setup count (timeouts, 5xx); a rejected merchant key
 * in one marketplace never blocks the provider for the others. State is per instance.
 */
@Component
public class ProviderHealth {

    private static final Logger log = LoggerFactory.getLogger(ProviderHealth.class);

    private final int threshold;
    private final long openForMillis;
    private final Clock clock;
    private final ConcurrentHashMap<String, State> states = new ConcurrentHashMap<>();

    private record State(int failures, long openUntil) {
    }

    public ProviderHealth(PaymentProperties properties, Clock clock) {
        this.threshold = properties.breakerFailures();
        this.openForMillis = properties.breakerOpenFor().toMillis();
        this.clock = clock;
    }

    private static String key(PaymentProvider provider, ProviderEnvironment environment) {
        return provider + ":" + environment;
    }

    /** False while the circuit is open. */
    public boolean available(PaymentProvider provider, ProviderEnvironment environment) {
        State state = states.get(key(provider, environment));
        return state == null || state.openUntil() <= clock.millis();
    }

    /** Throws {@link ProviderUnavailableException} while the circuit is open. */
    public void ensureAvailable(PaymentProvider provider, ProviderEnvironment environment) {
        if (!available(provider, environment)) {
            throw new ProviderUnavailableException(provider + " circuit is open");
        }
    }

    public void succeeded(PaymentProvider provider, ProviderEnvironment environment) {
        states.remove(key(provider, environment));
    }

    public void failed(PaymentProvider provider, ProviderEnvironment environment) {
        long now = clock.millis();
        State next = states.compute(key(provider, environment), (k, s) -> {
            int failures = (s == null ? 0 : s.failures()) + 1;
            return new State(failures, failures >= threshold ? now + openForMillis : 0);
        });
        if (next.failures() == threshold) {
            log.warn("{} ({}) is failing; not calling it for {} ms", provider, environment, openForMillis);
        }
    }
}
