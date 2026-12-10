package com.multivendor.marketplace.shared.kernel.client;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.error.CommonErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;

/**
 * Obtains this service's token from the auth service and caches it until shortly before it expires.
 * Thread-safe; at most one refresh runs at a time.
 */
public class ServiceTokenProvider {

    private static final Logger log = LoggerFactory.getLogger(ServiceTokenProvider.class);
    private static final long REFRESH_MARGIN_SECONDS = 60;

    private final RestClient tokenClient;
    private final InternalClientProperties properties;
    private final Clock clock;

    private volatile String token;
    private volatile Instant refreshAt = Instant.EPOCH;

    public ServiceTokenProvider(RestClient tokenClient, InternalClientProperties properties, Clock clock) {
        this.tokenClient = tokenClient;
        this.properties = properties;
        this.clock = clock;
    }

    public String getToken() {
        String current = token;
        if (current != null && clock.instant().isBefore(refreshAt)) {
            return current;
        }
        synchronized (this) {
            if (token == null || !clock.instant().isBefore(refreshAt)) {
                fetch();
            }
            return token;
        }
    }

    /** Forgets the cached token, e.g. after a 401, so the next call fetches a new one. */
    public synchronized void invalidate() {
        token = null;
        refreshAt = Instant.EPOCH;
    }

    private void fetch() {
        ApiResponse<ServiceToken> response;
        try {
            response = tokenClient.post()
                    .uri(properties.tokenUri())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("clientId", properties.clientId(), "clientSecret", properties.clientSecret()))
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
        } catch (RestClientException ex) {
            log.error("Could not obtain a service token for client {}: {}", properties.clientId(), ex.getMessage());
            throw new BusinessException(CommonErrorCode.SERVICE_UNAVAILABLE);
        }
        if (response == null || !response.status() || response.data() == null || response.data().accessToken() == null) {
            log.error("auth service returned no service token for client {}", properties.clientId());
            throw new BusinessException(CommonErrorCode.SERVICE_UNAVAILABLE);
        }
        long lifetime = Math.max(0, response.data().expiresIn() - REFRESH_MARGIN_SECONDS);
        token = response.data().accessToken();
        refreshAt = clock.instant().plusSeconds(lifetime);
    }
}
