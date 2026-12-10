package com.multivendor.marketplace.payment;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** eSewa's status API and Khalti's initiate and lookup APIs, answering whatever a test tells them to. */
final class ProviderStub {

    record Reply(int status, String body, long delayMillis) {
        static Reply json(String body) {
            return new Reply(200, body, 0);
        }
    }

    final HttpServer server;
    /** eSewa status answers by transaction_uuid; unknown ones are NOT_FOUND. */
    final Map<String, Function<String, Reply>> esewa = new ConcurrentHashMap<>();
    /** Khalti lookup answers by pidx; unknown ones are 404. */
    final Map<String, Reply> khaltiLookup = new ConcurrentHashMap<>();
    volatile Function<String, Reply> khaltiInitiate = this::defaultInitiate;
    final AtomicInteger initiateCalls = new AtomicInteger();
    final AtomicInteger esewaCalls = new AtomicInteger();
    volatile String lastKhaltiAuthorization;
    final Map<String, String> lastInitiateBody = new ConcurrentHashMap<>();

    ProviderStub() {
        try {
            server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/esewa/status/", ex -> {
            esewaCalls.incrementAndGet();
            Map<String, String> q = query(ex.getRequestURI().getRawQuery());
            String ref = q.getOrDefault("transaction_uuid", "");
            Function<String, Reply> answer = esewa.get(ref);
            send(ex, answer != null ? answer.apply(ref) : Reply.json(esewaBody(ref, q.get("product_code"), q.get("total_amount"), "NOT_FOUND", null)));
        });
        server.createContext("/khalti/epayment/initiate/", ex -> {
            initiateCalls.incrementAndGet();
            lastKhaltiAuthorization = ex.getRequestHeaders().getFirst("Authorization");
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            lastInitiateBody.put("body", body);
            send(ex, khaltiInitiate.apply(body));
        });
        server.createContext("/khalti/epayment/lookup/", ex -> {
            lastKhaltiAuthorization = ex.getRequestHeaders().getFirst("Authorization");
            Matcher m = Pattern.compile("\"pidx\"\\s*:\\s*\"([^\"]+)\"").matcher(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            String pidx = m.find() ? m.group(1) : "";
            send(ex, khaltiLookup.getOrDefault(pidx, new Reply(404, "{\"detail\":\"Not found.\",\"error_key\":\"validation_error\"}", 0)));
        });
        server.start();
    }

    String url() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    Reply defaultInitiate(String body) {
        Matcher m = Pattern.compile("\"purchase_order_id\"\\s*:\\s*\"([^\"]+)\"").matcher(body);
        String ref = m.find() ? m.group(1) : "x";
        String pidx = "pidx" + ref.replace("-", "").substring(0, 20);
        return Reply.json("{\"pidx\":\"" + pidx + "\",\"payment_url\":\"https://test-pay.khalti.com/?pidx=" + pidx
                + "\",\"expires_at\":\"2099-01-01T00:00:00+05:45\",\"expires_in\":1800}");
    }

    static String esewaBody(String ref, String productCode, String total, String status, String refId) {
        return "{\"product_code\":\"" + (productCode == null ? "EPAYTEST" : productCode) + "\",\"transaction_uuid\":\"" + ref
                + "\",\"total_amount\":" + (total == null ? "0" : total) + ",\"status\":\"" + status + "\",\"ref_id\":"
                + (refId == null ? "null" : "\"" + refId + "\"") + "}";
    }

    static String khaltiBody(String pidx, String status, long totalPaisa, String transactionId) {
        return "{\"pidx\":\"" + pidx + "\",\"total_amount\":" + totalPaisa + ",\"status\":\"" + status + "\",\"transaction_id\":"
                + (transactionId == null ? "null" : "\"" + transactionId + "\"") + ",\"fee\":0,\"refunded\":false}";
    }

    private static void send(HttpExchange ex, Reply reply) throws IOException {
        try {
            if (reply.delayMillis() > 0) {
                Thread.sleep(reply.delayMillis());
            }
            byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Content-Type", "application/json");
            ex.sendResponseHeaders(reply.status(), bytes.length);
            ex.getResponseBody().write(bytes);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException ignored) {
            // the client gave up (timeout tests)
        } finally {
            ex.close();
        }
    }

    private static Map<String, String> query(String raw) {
        Map<String, String> out = new HashMap<>();
        if (raw != null) {
            for (String pair : raw.split("&")) {
                int i = pair.indexOf('=');
                if (i > 0) {
                    out.put(URLDecoder.decode(pair.substring(0, i), StandardCharsets.UTF_8), URLDecoder.decode(pair.substring(i + 1), StandardCharsets.UTF_8));
                }
            }
        }
        return out;
    }
}
