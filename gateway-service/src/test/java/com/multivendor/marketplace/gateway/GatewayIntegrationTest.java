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

    static {
        // Lets the test send another host name, as a browser on a marketplace's own domain would.
        System.setProperty("jdk.httpclient.allowRestrictedHeaders", "host");
    }

    static final HttpServer UPSTREAM = startUpstream();
    static final AtomicReference<String> LAST_TRACE_ID = new AtomicReference<>();
    static final AtomicReference<String> LAST_PATH = new AtomicReference<>();
    static final AtomicReference<String> LAST_TENANT = new AtomicReference<>();
    static final java.util.concurrent.atomic.AtomicInteger LOOKUPS = new java.util.concurrent.atomic.AtomicInteger();
    static final String HIMAL = "0193a000-0000-7000-8000-000000000001";
    static final HttpClient HTTP = HttpClient.newHttpClient();
    static final JsonMapper JSON = new JsonMapper();

    @LocalServerPort
    int port;

    @DynamicPropertySource
    static void routes(DynamicPropertyRegistry registry) {
        registry.add("AUTH_URL", () -> "http://localhost:" + UPSTREAM.getAddress().getPort());
        registry.add("VENDOR_URL", () -> "http://localhost:" + freePort());
        registry.add("TENANT_URL", () -> "http://localhost:" + UPSTREAM.getAddress().getPort());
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
    void browsersMaySendEveryHeaderTheApiReads() throws Exception {
        HttpResponse<String> preflight = send(HttpRequest.newBuilder(uri("/api/v1/payments"))
                .header("Origin", "http://localhost:3000")
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "authorization,content-type,x-tenant,idempotency-key,x-device-id,x-device-name,x-client-platform,x-app-version")
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody()));
        assertThat(preflight.statusCode()).isEqualTo(200);
        assertThat(preflight.headers().firstValue("Access-Control-Allow-Headers").orElse("").toLowerCase())
                .contains("idempotency-key", "x-device-id", "x-tenant", "authorization");

        HttpResponse<String> foreign = send(HttpRequest.newBuilder(uri("/api/v1/payments"))
                .header("Origin", "https://evil.example")
                .header("Access-Control-Request-Method", "POST")
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody()));
        assertThat(foreign.statusCode()).isEqualTo(403);
    }

    @Test
    void servesOneSwaggerUiForEveryServiceAndOnlyPublicDocuments() throws Exception {
        HttpResponse<String> config = send(HttpRequest.newBuilder(uri("/v3/api-docs/swagger-config")).GET());
        assertThat(config.statusCode()).isEqualTo(200);
        assertThat(config.body()).contains("/docs/auth-service/v3/api-docs/public", "/docs/catalog-service/v3/api-docs/public",
                "/docs/vendor-service/v3/api-docs/public", "/docs/inventory-service/v3/api-docs/public",
                "/docs/device-service/v3/api-docs/public", "/docs/order-service/v3/api-docs/public",
                "/docs/payment-service/v3/api-docs/public", "/docs/scheduler-service/v3/api-docs/public",
                "/docs/tenant-service/v3/api-docs/public", "/docs/communication-service/v3/api-docs/public",
                "/docs/transfer-service/v3/api-docs/public",
                "/docs/finance-service/v3/api-docs/public", "/docs/accounting-service/v3/api-docs/public");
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

    @Test
    void theGatewayAloneDecidesWhichMarketplaceARequestIsFor() throws Exception {
        // A client-supplied X-Tenant-Id never reaches a service.
        send(HttpRequest.newBuilder(uri("/api/v1/users/me")).header("X-Tenant-Id", HIMAL).GET());
        assertThat(LAST_TENANT.get()).isNull();

        // The marketplace id is checked, then served from the cache.
        int before = LOOKUPS.get();
        for (int i = 0; i < 3; i++) {
            send(HttpRequest.newBuilder(uri("/api/v1/users/me")).header("X-Tenant", HIMAL.toUpperCase())
                    .header("X-Tenant-Id", "0193a000-0000-7000-8000-0000000000ff").GET());
            assertThat(LAST_TENANT.get()).isEqualTo(HIMAL);
        }
        assertThat(LOOKUPS.get() - before).isEqualTo(1);

        // The platform console needs no lookup; unknown ids, slugs and junk are refused before any service.
        send(HttpRequest.newBuilder(uri("/api/v1/users/me")).header("X-Tenant", "platform").GET());
        assertThat(LAST_TENANT.get()).isEqualTo("platform");
        for (String slug : new String[]{"0193a000-0000-7000-8000-00000000dead", "himalbazaar", "../etc", "a b"}) {
            HttpResponse<String> unknown = send(HttpRequest.newBuilder(uri("/api/v1/users/me")).header("X-Tenant", slug).GET());
            assertThat(unknown.statusCode()).as(slug).isEqualTo(404);
            assertEnvelope(unknown.body(), "TENANT_NOT_FOUND");
        }
    }

    @Test
    void aMarketplacesOwnDomainSelectsIt() throws Exception {
        send(HttpRequest.newBuilder(uri("/api/v1/users/me")).header("Host", "shop.himalbazaar.test").GET());
        assertThat(LAST_TENANT.get()).isEqualTo(HIMAL);
        // An unknown host just carries no marketplace.
        send(HttpRequest.newBuilder(uri("/api/v1/users/me")).header("Host", "elsewhere.example").GET());
        assertThat(LAST_TENANT.get()).isNull();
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
            server.createContext("/internal/v1/auth/service-token", exchange -> reply(exchange, 200,
                    "{\"accessToken\":\"gateway-token\",\"tokenType\":\"Bearer\",\"expiresIn\":900}"));
            // tenant-service: one marketplace, "himalbazaar", also reachable at shop.himalbazaar.test.
            server.createContext("/internal/v1/tenants/resolve", exchange -> {
                LOOKUPS.incrementAndGet();
                String query = String.valueOf(exchange.getRequestURI().getQuery());
                boolean known = query.contains("slug=himalbazaar") || query.contains("host=shop.himalbazaar.test");
                boolean authorised = "Bearer gateway-token".equals(exchange.getRequestHeaders().getFirst("Authorization"));
                if (known && authorised) {
                    reply(exchange, 200, "{\"tenantId\":\"" + HIMAL + "\",\"slug\":\"himalbazaar\",\"name\":\"HimalBazaar\",\"status\":\"ACTIVE\"}");
                } else {
                    byte[] body = "{\"status\":false,\"code\":\"TENANT_NOT_FOUND\",\"message\":\"x\",\"data\":null,\"errors\":null,\"timestamp\":null,\"traceId\":null}"
                            .getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(404, body.length);
                    exchange.getResponseBody().write(body);
                    exchange.close();
                }
            });
            server.createContext("/internal/v1/tenants/" + HIMAL + "/entitlements", exchange -> {
                LOOKUPS.incrementAndGet();
                reply(exchange, 200, "{\"tenantId\":\"" + HIMAL + "\",\"slug\":\"himalbazaar\",\"name\":\"HimalBazaar\",\"status\":\"ACTIVE\",\"version\":1,\"features\":[],\"limits\":{},\"settings\":{}}");
            });
            server.createContext("/internal/v1/tenants/0193a000-0000-7000-8000-00000000dead/entitlements", exchange -> {
                byte[] body = "{\"status\":false,\"code\":\"TENANT_NOT_FOUND\",\"message\":\"x\",\"data\":null,\"errors\":null,\"timestamp\":null,\"traceId\":null}"
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(404, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.createContext("/", exchange -> {
                LAST_TENANT.set(exchange.getRequestHeaders().getFirst("X-Tenant-Id"));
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

    private static void reply(com.sun.net.httpserver.HttpExchange exchange, int status, String data) throws IOException {
        byte[] body = ("{\"status\":true,\"code\":\"SUCCESS\",\"message\":\"ok\",\"data\":" + data
                + ",\"errors\":null,\"timestamp\":null,\"traceId\":null}").getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    private static int freePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
