package com.multivendor.marketplace.gateway;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/** Real HTTP through the gateway to a stub upstream (auth) and a dead upstream (vendor). */
@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "mvm.gateway.auth-rate-limit=3")
class GatewayIntegrationTest {

    static final HttpServer UPSTREAM = startUpstream();
    static final AtomicReference<String> LAST_TRACE_ID = new AtomicReference<>();
    static final AtomicReference<String> LAST_PATH = new AtomicReference<>();
    static final HttpClient HTTP = HttpClient.newHttpClient();
    static final JsonMapper JSON = new JsonMapper();

    @LocalServerPort
    int port;

    @DynamicPropertySource
    static void routes(DynamicPropertyRegistry registry) {
        registry.add("AUTH_URL", () -> "http://localhost:" + UPSTREAM.getAddress().getPort());
        registry.add("VENDOR_URL", () -> "http://localhost:" + freePort());
    }

    @AfterAll
    static void stop() {
        UPSTREAM.stop(0);
    }

    @Test
    void proxiesPublicRoutesAndPropagatesTheTraceId() throws Exception {
        HttpResponse<String> response = send(HttpRequest.newBuilder(uri("/api/v1/users/me"))
                .header("X-Request-Id", "frontend-trace-12345").GET());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(JSON.readTree(response.body()).get("data").get("ok").asBoolean()).isTrue();
        assertThat(LAST_TRACE_ID.get()).isEqualTo("frontend-trace-12345");
        assertThat(response.headers().firstValue("X-Request-Id")).contains("frontend-trace-12345");
    }

    @Test
    void servesOneSwaggerUiForEveryServiceAndOnlyPublicDocuments() throws Exception {
        HttpResponse<String> config = send(HttpRequest.newBuilder(uri("/v3/api-docs/swagger-config")).GET());
        assertThat(config.statusCode()).isEqualTo(200);
        assertThat(config.body()).contains("/docs/auth-service/v3/api-docs/public", "/docs/catalog-service/v3/api-docs/public",
                "/docs/vendor-service/v3/api-docs/public", "/docs/inventory-service/v3/api-docs/public",
                "/docs/device-service/v3/api-docs/public", "/docs/order-service/v3/api-docs/public");
        HttpResponse<String> ui = send(HttpRequest.newBuilder(uri("/swagger-ui/index.html")).GET());
        assertThat(ui.statusCode()).isEqualTo(200);
        assertThat(ui.headers().firstValue("Content-Security-Policy")).hasValueSatisfying(csp -> assertThat(csp).contains("script-src 'self'"));
        // The public document is proxied to the service; the internal one is not routed at all.
        assertThat(send(HttpRequest.newBuilder(uri("/docs/auth-service/v3/api-docs/public")).GET()).statusCode()).isEqualTo(200);
        assertThat(LAST_PATH.get()).isEqualTo("/v3/api-docs/public");
        HttpResponse<String> internal = send(HttpRequest.newBuilder(uri("/docs/auth-service/v3/api-docs/internal")).GET());
        assertThat(internal.statusCode()).isEqualTo(404);
        assertEnvelope(internal.body(), "NOT_FOUND");
    }

    @Test
    void replacesUnsafeTraceIds() throws Exception {
        send(HttpRequest.newBuilder(uri("/api/v1/users/me")).header("X-Request-Id", "bad id\twith<script>").GET());
        assertThat(LAST_TRACE_ID.get()).matches("^[A-Za-z0-9._-]{8,64}$");
    }

    @Test
    void neverRoutesInternalOrActuatorPathsOfServices() throws Exception {
        for (String path : new String[]{"/internal/v1/auth/service-token", "/internal/v1/users/x", "/api/v1/unknown", "/actuator/env"}) {
            HttpResponse<String> response = send(HttpRequest.newBuilder(uri(path)).GET());
            assertThat(response.statusCode()).as(path).isEqualTo(404);
            assertEnvelope(response.body(), "NOT_FOUND");
        }
        assertThat(send(HttpRequest.newBuilder(uri("/actuator/health")).GET()).statusCode()).isEqualTo(200);
    }

    @Test
    void aDownServiceAnswersWithTheSameEnvelope() throws Exception {
        HttpResponse<String> response = send(HttpRequest.newBuilder(uri("/api/v1/stores")).GET());
        assertThat(response.statusCode()).isEqualTo(503);
        assertEnvelope(response.body(), "SERVICE_UNAVAILABLE");
        assertThat(response.headers().firstValue("X-Content-Type-Options")).contains("nosniff");
    }

    @Test
    void credentialEndpointsAreRateLimitedPerClient() throws Exception {
        int limited = 0;
        String retryAfter = null;
        for (int i = 0; i < 5; i++) {
            HttpResponse<String> response = send(HttpRequest.newBuilder(uri("/api/v1/auth/login"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"email\":\"a@b.c\",\"password\":\"x\"}")));
            if (response.statusCode() == 429) {
                limited++;
                retryAfter = response.headers().firstValue("Retry-After").orElse(null);
                assertEnvelope(response.body(), "TOO_MANY_REQUESTS");
            }
        }
        assertThat(limited).isEqualTo(2);
        assertThat(retryAfter).isNotNull();
    }

    private void assertEnvelope(String body, String code) {
        JsonNode node = JSON.readTree(body);
        assertThat(node.propertyNames()).containsExactly("status", "code", "message", "data", "errors", "timestamp", "traceId");
        assertThat(node.get("status").asBoolean()).isFalse();
        assertThat(node.get("code").asString()).isEqualTo(code);
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws IOException, InterruptedException {
        return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private static HttpServer startUpstream() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/", exchange -> {
                LAST_TRACE_ID.set(exchange.getRequestHeaders().getFirst("X-Request-Id"));
                LAST_PATH.set(exchange.getRequestURI().getPath());
                byte[] body = "{\"status\":true,\"code\":\"SUCCESS\",\"message\":\"ok\",\"data\":{\"ok\":true},\"errors\":null,\"timestamp\":null,\"traceId\":null}"
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static int freePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
