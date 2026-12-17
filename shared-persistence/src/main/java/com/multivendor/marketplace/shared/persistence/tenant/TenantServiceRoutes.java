package com.multivendor.marketplace.shared.persistence.tenant;

import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.PqcBox;
import com.multivendor.marketplace.shared.kernel.tenant.TenantContext;
import com.multivendor.marketplace.shared.kernel.tenant.TenantDirectoryClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.security.KeyPair;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Routes from tenant-service ({@code POST /internal/v1/tenants/{id}/database}). The password arrives sealed to this
 * instance's ML-KEM-1024 key pair, made at start-up and held only in memory, so it never crosses the network readable
 * and is never written down. Copies are kept for {@link #MAX_AGE}; when tenant-service cannot be reached, the last copy
 * is used (a database password does not stop working because tenant-service is down).
 */
public class TenantServiceRoutes implements MarketplaceRoutes {

    static final Duration MAX_AGE = Duration.ofMinutes(10);
    private static final Logger log = LoggerFactory.getLogger(TenantServiceRoutes.class);

    private final TenantDirectoryClient directory;
    private final Clock clock;
    private final KeyPair keys = PqcBox.generateKeyPair();
    private final String publicKey = PqcBox.encodePublicKey(keys.getPublic());
    private final Map<String, Cached> cache = new ConcurrentHashMap<>();

    public TenantServiceRoutes(TenantDirectoryClient directory, Clock clock) {
        this.directory = directory;
        this.clock = clock;
    }

    @Override
    public Optional<MarketplaceRoute> find(String tenantKey) {
        String key = TenantContext.normalize(tenantKey);
        Cached cached = cache.get(key);
        if (cached != null && cached.loadedAt().plus(MAX_AGE).isAfter(clock.instant())) {
            return Optional.of(cached.route());
        }
        return load(key, cached);
    }

    @Override
    public Optional<MarketplaceRoute> refresh(String tenantKey) {
        String key = TenantContext.normalize(tenantKey);
        return load(key, cache.get(key));
    }

    private Optional<MarketplaceRoute> load(String key, Cached cached) {
        UUID tenantId = UUID.fromString(key);
        TenantDirectoryClient.DatabaseRoute answer;
        try {
            answer = directory.database(tenantId, new TenantDirectoryClient.DatabaseRouteRequest(publicKey)).data();
        } catch (BusinessException ex) {
            int status = ex.getErrorCode().httpStatus().value();
            if (status == 404 || status == 409) {          // unknown marketplace, or its database is not created yet
                cache.remove(key);
                return Optional.empty();
            }
            return lastCopy(key, cached, ex);
        } catch (RuntimeException ex) {
            return lastCopy(key, cached, ex);
        }
        String password = PqcBox.open(keys.getPrivate(), answer.sealedPassword(), "db-password:" + key);
        MarketplaceRoute route = new MarketplaceRoute(answer.jdbcUrl(), answer.database(), answer.username(), password, answer.version(),
                answer.directJdbcUrl());
        cache.put(key, new Cached(route, clock.instant()));
        return Optional.of(route);
    }

    private Optional<MarketplaceRoute> lastCopy(String key, Cached cached, RuntimeException ex) {
        if (cached == null) {
            throw new IllegalStateException("tenant-service did not give the database of marketplace " + key, ex);
        }
        log.warn("Marketplace {}: tenant-service unreachable, using the database route from {}", key, cached.loadedAt());
        return Optional.of(cached.route());
    }

    private record Cached(MarketplaceRoute route, Instant loadedAt) {
    }
}
