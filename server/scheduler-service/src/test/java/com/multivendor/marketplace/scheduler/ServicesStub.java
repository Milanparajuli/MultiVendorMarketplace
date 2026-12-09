package com.multivendor.marketplace.scheduler;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.function.Function;

/** tenant-service's marketplace list and the job endpoints of the services that own jobs, answering what a test says. */
final class ServicesStub {

    record Reply(int status, String body, long delayMillis) {
        static Reply ok(String data) {
            return new Reply(200, "{\"status\":true,\"code\":\"OK\",\"message\":\"ok\",\"data\":" + data + "}", 0);
        }

        static Reply outcome(String outcome, int processed, boolean more, String note) {
            return ok("{\"outcome\":\"" + outcome + "\",\"processed\":" + processed + ",\"more\":" + more + ",\"note\":"
                    + (note == null ? "null" : "\"" + note + "\"") + "}");
        }
    }

    /** One request the scheduler made: which job, for which marketplace, with what body. */
    record Call(String method, String path, String tenant, String body) {
    }

    final HttpServer server;
    final List<Call> calls = new CopyOnWriteArrayList<>();
    volatile Reply marketplaces = Reply.ok("[]");
    /** Answers by job key; unknown keys succeed with nothing to do. */
    final Map<String, Function<String, Reply>> jobs = new ConcurrentHashMap<>();
    volatile int pauseStatus = 200;

    ServicesStub() {
        try {
            server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/internal/v1/tenants", ex -> send(ex, marketplaces));
        // auth-service's service tokens: the stub services do not check them.
        server.createContext("/internal/v1/auth/service-token", ex -> send(ex,
                Reply.ok("{\"accessToken\":\"stub-token\",\"tokenType\":\"Bearer\",\"expiresIn\":3600}")));
        server.createContext("/internal/v1/jobs/", ex -> {
            String path = ex.getRequestURI().getPath();
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String tenant = ex.getRequestHeaders().getFirst("X-Tenant-Id");
            calls.add(new Call(ex.getRequestMethod(), path, tenant, body));
            String key = path.substring("/internal/v1/jobs/".length()).replaceAll("/.*", "");
            if (path.endsWith("/pause")) {
                send(ex, pauseStatus == 200 ? Reply.ok("null") : new Reply(pauseStatus, "{}", 0));
            } else {
                send(ex, jobs.getOrDefault(key, t -> Reply.outcome("SUCCEEDED", 0, false, null)).apply(tenant));
            }
        });
        server.start();
    }

    String url() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    List<Call> runs(String jobKey, String tenant) {
        return calls.stream().filter(c -> c.method().equals("POST") && c.path().equals("/internal/v1/jobs/" + jobKey + "/runs")
                && tenant.equals(c.tenant())).toList();
    }

    List<Call> pauses(String jobKey, String tenant) {
        return calls.stream().filter(c -> c.method().equals("PUT") && c.path().equals("/internal/v1/jobs/" + jobKey + "/pause")
                && tenant.equals(c.tenant())).toList();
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
            // the client gave up
        } finally {
            ex.close();
        }
    }
}
