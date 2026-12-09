package com.multivendor.marketplace.communication.channel;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.auth.oauth2.ServiceAccountCredentials;
import com.multivendor.marketplace.communication.config.CommunicationProperties;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Firebase Cloud Messaging, HTTP v1 API. Signs in with the service account in {@code mvm.communication.push.credentials-file};
 * without one, push is off and {@link #enabled()} is false. A token FCM reports as unregistered (404) or invalid (400) is
 * {@link PushResult#TOKEN_REJECTED}; 429 and 5xx are retried later.
 */
@Component
public class FcmPushGateway implements PushGateway {

    private static final Logger log = LoggerFactory.getLogger(FcmPushGateway.class);
    private static final String SCOPE = "https://www.googleapis.com/auth/firebase.messaging";

    private final GoogleCredentials credentials;
    private final String projectId;
    private final RestClient http;

    public FcmPushGateway(CommunicationProperties properties) {
        org.springframework.http.client.SimpleClientHttpRequestFactory requests = new org.springframework.http.client.SimpleClientHttpRequestFactory();
        requests.setConnectTimeout(java.time.Duration.ofSeconds(5));
        requests.setReadTimeout(java.time.Duration.ofSeconds(10));
        this.http = RestClient.builder().baseUrl(properties.push().endpoint()).requestFactory(requests).build();
        if (!properties.push().enabled()) {
            this.credentials = null;
            this.projectId = null;
            log.info("Push notifications are off: no Firebase credentials configured.");
            return;
        }
        try (InputStream in = new FileInputStream(properties.push().credentialsFile())) {
            ServiceAccountCredentials account = ServiceAccountCredentials.fromStream(in);
            this.credentials = account.createScoped(List.of(SCOPE));
            this.projectId = account.getProjectId();
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read the Firebase credentials file", e);
        }
    }

    @Override
    public boolean enabled() {
        return credentials != null;
    }

    @Override
    public PushResult send(String token, String title, String body, Map<String, String> data) {
        if (!enabled()) {
            throw new DeliveryException("Push notifications are off.");
        }
        Map<String, Object> message = Map.of("message", Map.of(
                "token", token,
                "notification", Map.of("title", title, "body", body),
                "data", data,
                "android", Map.of("priority", "high"),
                "apns", Map.of("payload", Map.of("aps", Map.of("sound", "default")))));
        try {
            return http.post().uri("/v1/projects/{project}/messages:send", projectId)
                    .header("Authorization", "Bearer " + accessToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(message)
                    .exchange((request, response) -> outcome(response.getStatusCode()));
        } catch (DeliveryException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new DeliveryException("FCM could not be reached: " + e.getClass().getSimpleName(), e);
        }
    }

    private PushResult outcome(HttpStatusCode status) {
        if (status.is2xxSuccessful()) {
            return PushResult.SENT;
        }
        if (status.value() == 404 || status.value() == 400) {
            return PushResult.TOKEN_REJECTED;
        }
        throw new DeliveryException("FCM answered " + status.value());
    }

    private String accessToken() {
        try {
            credentials.refreshIfExpired();
            return credentials.getAccessToken().getTokenValue();
        } catch (IOException e) {
            throw new DeliveryException("Could not sign in to Firebase: " + e.getClass().getSimpleName(), e);
        }
    }
}
