package com.multivendor.marketplace.scheduler;

import com.multivendor.marketplace.shared.kernel.security.Role;
import com.multivendor.marketplace.scheduler.job.MarketplaceSync;
import com.multivendor.marketplace.scheduler.run.Dispatcher;
import com.multivendor.marketplace.scheduler.run.PausePusher;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Marketplaces' jobs run on their own schedules, against stubs of tenant-service and the job-owning services. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(SchedulerTestSupport.class)
class SchedulerFlowIntegrationTest {

    static final ServicesStub STUB = new ServicesStub();
    static final List<String> JOBS = List.of("catalog.recommendations", "communication.cleanup", "inventory.expire-holds",
            "order.acceptance-deadlines", "order.cart-reminders", "order.payment-deadlines", "payment.idempotency-cleanup",
            "payment.reconcile", "payment.verification-reminders");

    @DynamicPropertySource
    static void services(DynamicPropertyRegistry registry) {
        registry.add("mvm.tenancy.tenant-url", STUB::url);
        registry.add("mvm.internal-client.token-uri", () -> STUB.url() + "/internal/v1/auth/service-token");
        registry.add("mvm.scheduler.services.order-service", STUB::url);
        registry.add("mvm.scheduler.services.inventory-service", STUB::url);
        registry.add("mvm.scheduler.services.payment-service", STUB::url);
        registry.add("mvm.scheduler.services.communication-service", STUB::url);
        registry.add("mvm.scheduler.services.catalog-service", STUB::url);
    }

    @AfterAll
    static void stop() {
        STUB.server.stop(0);
    }

    @Autowired
    MockMvc mvc;
    @Autowired
    JsonMapper json;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    MarketplaceSync sync;
    @Autowired
    Dispatcher dispatcher;
    @Autowired
    PausePusher pusher;

    final String superAdmin = SchedulerTestSupport.userToken(UUID.randomUUID(), "platform", Role.SUPER_ADMIN);
    UUID shop;

    @BeforeEach
    void setUp() {
        shop = UUID.randomUUID();
        STUB.jobs.clear();
        STUB.pauseStatus = 200;
        marketplaces(Map.of(shop, "ACTIVE"));
        sync.sync();
    }

    @Test
    void everyMarketplaceThatIsOpenGetsEveryJobAndOnlyThose() throws Exception {
        UUID provisioning = UUID.randomUUID();
        UUID closed = UUID.randomUUID();
        marketplaces(Map.of(shop, "ACTIVE", provisioning, "PROVISIONING", closed, "TERMINATED"));
        sync.sync();
        assertThat(jobKeys(shop)).containsExactlyElementsOf(JOBS);
        assertThat(jdbc.sql("select count(*) from tenant_jobs where tenant_id in (:a, :b) and next_run_at is not null")
                .param("a", provisioning).param("b", closed).query(Long.class).single()).isZero();
        // tenant-service unreachable: nothing changes, jobs carry on.
        STUB.marketplaces = new ServicesStub.Reply(503, "{}", 0);
        sync.sync();
        assertThat(dueCount(shop)).isEqualTo(JOBS.size());
        // Set up later: its jobs start; closed later: they stop.
        marketplaces(Map.of(shop, "ACTIVE", provisioning, "ACTIVE"));
        sync.sync();
        assertThat(dueCount(provisioning)).isEqualTo(JOBS.size());
        marketplaces(Map.of(shop, "TERMINATED", provisioning, "ACTIVE"));
        sync.sync();
        assertThat(dueCount(shop)).isZero();
        marketplaces(Map.of(shop, "SUSPENDED", provisioning, "ACTIVE"));
        sync.sync();
        // A suspended marketplace keeps its jobs: held stock and payments in flight still need them.
        assertThat(dueCount(shop)).isEqualTo(JOBS.size());
    }

    @Test
    void dueJobsRunForTheirMarketplaceAndTheNextRunFollowsTheOutcome() throws Exception {
        STUB.jobs.put("order.payment-deadlines", t -> ServicesStub.Reply.outcome("SUCCEEDED", 500, true, null));
        STUB.jobs.put("inventory.expire-holds", t -> ServicesStub.Reply.outcome("SKIPPED", 0, false, "Paused: maintenance"));
        STUB.jobs.put("payment.reconcile", t -> new ServicesStub.Reply(500, "{\"status\":500,\"code\":\"INTERNAL_ERROR\",\"message\":\"x\"}", 0));
        dueNow(shop);
        Instant before = Instant.now();
        dispatcher.runDueNow();

        // Each job was asked once, for this marketplace, with its budget and when it will be asked next.
        for (String job : JOBS) {
            assertThat(STUB.runs(job, shop.toString())).as(job).hasSize(1);
        }
        JsonNode request = json.readTree(STUB.runs("order.payment-deadlines", shop.toString()).getFirst().body());
        assertThat(request.get("trigger").asString()).isEqualTo("SCHEDULED");
        assertThat(request.get("maxItems").asInt()).isEqualTo(500);
        assertThat(request.get("maxSeconds").asInt()).isEqualTo(45);
        assertThat(request.get("nextExpectedAt").asString()).isNotBlank();

        // Work left: again in a second. Skipped: on schedule, not a failure. Failed: retried sooner, never later.
        assertThat(nextRun(shop, "order.payment-deadlines")).isBefore(before.plusSeconds(5));
        assertThat(state(shop, "inventory.expire-holds").get("last_outcome")).isEqualTo("SKIPPED");
        assertThat(state(shop, "inventory.expire-holds").get("consecutive_failures")).isEqualTo(0);
        assertThat(nextRun(shop, "inventory.expire-holds")).isBetween(before.plusSeconds(55), before.plusSeconds(65));
        assertThat(state(shop, "payment.reconcile").get("last_outcome")).isEqualTo("UNREACHABLE");
        assertThat(nextRun(shop, "payment.reconcile")).isBefore(before.plusSeconds(31));
        // A daily cron runs at 03:30 in the marketplace's time zone (Asia/Kathmandu by default).
        ZonedDateTime daily = nextRun(shop, "payment.idempotency-cleanup").atZone(ZoneId.of("Asia/Kathmandu"));
        assertThat(daily.getHour()).isEqualTo(3);
        assertThat(daily.getMinute()).isEqualTo(30);
        assertThat(jdbc.sql("select count(*) from job_runs where tenant_id = :t and status = 'RUNNING'").param("t", shop).query(Long.class).single()).isZero();

        // Three failures in a row: flagged for the super-admin.
        for (int i = 0; i < 2; i++) {
            jdbc.sql("update tenant_jobs set next_run_at = now() where tenant_id = :t and job_key = 'payment.reconcile'").param("t", shop).update();
            dispatcher.runDueNow();
        }
        call(get("/api/v1/platform/tenants/" + shop + "/jobs"), superAdmin, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.key == 'payment.reconcile')].failing").value(true))
                .andExpect(jsonPath("$.data[?(@.key == 'payment.reconcile')].consecutiveFailures").value(3))
                .andExpect(jsonPath("$.data[?(@.key == 'inventory.expire-holds')].lastNote").value("Paused: maintenance"));
        call(get("/api/v1/platform/jobs"), superAdmin, null)
                .andExpect(jsonPath("$.data[?(@.key == 'payment.reconcile')].marketplacesFailing").value(org.hamcrest.Matchers.hasItem(
                        org.hamcrest.Matchers.greaterThanOrEqualTo(1))));
        // It recovers: the count resets.
        STUB.jobs.remove("payment.reconcile");
        jdbc.sql("update tenant_jobs set next_run_at = now() where tenant_id = :t and job_key = 'payment.reconcile'").param("t", shop).update();
        dispatcher.runDueNow();
        assertThat(state(shop, "payment.reconcile").get("consecutive_failures")).isEqualTo(0);

        // History, newest first, filterable.
        call(get("/api/v1/platform/job-runs?tenantId=" + shop + "&jobKey=payment.reconcile&size=2"), superAdmin, null)
                .andExpect(jsonPath("$.data.content.length()").value(2)).andExpect(jsonPath("$.data.hasMore").value(true))
                .andExpect(jsonPath("$.data.content[0].status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.data.content[1].status").value("UNREACHABLE"));
    }

    @Test
    void theSuperAdminSetsEachMarketplacesScheduleWithinTheJobsBounds() throws Exception {
        String job = "/api/v1/platform/tenants/" + shop + "/jobs/order.payment-deadlines";
        call(put(job + "/schedule"), superAdmin, Map.of("every", "PT5M", "reason", "Small shop, fewer checks"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.schedule").value("every PT5M"))
                .andExpect(jsonPath("$.data.customSchedule").value(true));
        assertThat(nextRun(shop, "order.payment-deadlines")).isBetween(Instant.now().plusSeconds(290), Instant.now().plusSeconds(310));
        // Faster than the job allows, by interval or by cron: refused.
        call(put(job + "/schedule"), superAdmin, Map.of("every", "PT5S", "reason", "Way too often"))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("SCHEDULE_TOO_FREQUENT"));
        call(put(job + "/schedule"), superAdmin, Map.of("cron", "* * * * * *", "reason", "Every second please"))
                .andExpect(jsonPath("$.code").value("SCHEDULE_TOO_FREQUENT"));
        call(put(job + "/schedule"), superAdmin, Map.of("cron", "61 * * * * *", "reason", "Not a real cron"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("cron"));
        call(put(job + "/schedule"), superAdmin, Map.of("every", "PT5M", "cron", "0 0 * * * *", "reason", "Both at once"))
                .andExpect(status().isBadRequest());
        call(put("/api/v1/platform/tenants/" + shop + "/jobs/order.no-such-job/schedule"), superAdmin, Map.of("every", "PT5M", "reason", "Unknown job"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("JOB_NOT_FOUND"));
        call(get("/api/v1/platform/tenants/" + UUID.randomUUID() + "/jobs"), superAdmin, null)
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("MARKETPLACE_NOT_SCHEDULED"));
        // A nightly cron in the marketplace's time zone.
        call(put(job + "/schedule"), superAdmin, Map.of("cron", "0 0 2 * * *", "reason", "Once a night is enough"))
                .andExpect(jsonPath("$.data.schedule").value("cron 0 0 2 * * *"));
        assertThat(nextRun(shop, "order.payment-deadlines").atZone(ZoneId.of("Asia/Kathmandu")).getHour()).isEqualTo(2);
        call(delete(job + "/schedule"), superAdmin, null).andExpect(jsonPath("$.data.schedule").value("every PT1M"))
                .andExpect(jsonPath("$.data.customSchedule").value(false));
        assertThat(jdbc.sql("select count(*) from audit_log where entity_id = :e").param("e", shop + "/order.payment-deadlines")
                .query(Long.class).single()).isEqualTo(3);

        // Only the platform's super-admin.
        call(get("/api/v1/platform/jobs"), SchedulerTestSupport.userToken(UUID.randomUUID(), "platform", Role.ADMIN), null)
                .andExpect(status().isForbidden());
        call(get("/api/v1/platform/jobs"), SchedulerTestSupport.userToken(UUID.randomUUID(), Role.ADMIN, Role.SUPER_ADMIN), null)
                .andExpect(status().isForbidden());
    }

    @Test
    void pausedJobsDoNotRunAnywhereAndTheOwningServiceIsTold() throws Exception {
        String job = "/api/v1/platform/tenants/" + shop + "/jobs/order.acceptance-deadlines";
        call(put(job + "/pause"), superAdmin, Map.of("reason", "Store holiday week"))
                .andExpect(jsonPath("$.data.paused").value(true)).andExpect(jsonPath("$.data.nextRunAt").doesNotExist());
        // Its service learns it too (so its fallback does not run it); retried until it has it.
        STUB.pauseStatus = 503;
        pusher.push();
        STUB.pauseStatus = 200;
        pusher.push();
        assertThat(STUB.pauses("order.acceptance-deadlines", shop.toString()))
                .anySatisfy(c -> assertThat(c.body()).contains("\"paused\":true", "Store holiday week"));
        dueNow(shop);
        jdbc.sql("update tenant_jobs set next_run_at = now() where tenant_id = :t").param("t", shop).update();
        dispatcher.runDueNow();
        assertThat(STUB.runs("order.acceptance-deadlines", shop.toString())).isEmpty();
        assertThat(STUB.runs("order.payment-deadlines", shop.toString())).hasSize(1);
        // "Run now" while paused is refused with the reason.
        call(post(job + "/runs"), superAdmin, null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("JOB_PAUSED"));

        // Resumed: it runs soon, once, as a manual-free scheduled run; "run now" is recorded as MANUAL.
        call(delete(job + "/pause"), superAdmin, null).andExpect(jsonPath("$.data.paused").value(false));
        dispatcher.runDueNow();
        assertThat(STUB.runs("order.acceptance-deadlines", shop.toString())).hasSize(1);
        call(post(job + "/runs"), superAdmin, null).andExpect(status().isOk());
        dispatcher.runDueNow();
        assertThat(json.readTree(STUB.runs("order.acceptance-deadlines", shop.toString()).getLast().body()).get("trigger").asString())
                .isEqualTo("MANUAL");

        // A pause with an end resumes by itself.
        call(put(job + "/pause"), superAdmin, Map.of("reason", "Short maintenance", "until", Instant.now().plusSeconds(60).toString()));
        jdbc.sql("update tenant_jobs set paused_until = now() - interval '1 second', next_run_at = now() - interval '1 second' where tenant_id = :t and job_key = 'order.acceptance-deadlines'")
                .param("t", shop).update();
        dispatcher.runDueNow();
        assertThat(STUB.runs("order.acceptance-deadlines", shop.toString())).hasSize(3);
        assertThat(state(shop, "order.acceptance-deadlines").get("paused")).isEqualTo(false);
        call(put(job + "/pause"), superAdmin, Map.of("reason", "Already over", "until", Instant.now().minusSeconds(60).toString()))
                .andExpect(status().isBadRequest());

        // Paused everywhere: no marketplace runs it until resumed.
        call(put("/api/v1/platform/jobs/payment.reconcile/pause"), superAdmin, Map.of("reason", "eSewa API migration"))
                .andExpect(jsonPath("$.data[?(@.key == 'payment.reconcile')].pausedEverywhere").value(true));
        jdbc.sql("update tenant_jobs set next_run_at = now() where tenant_id = :t").param("t", shop).update();
        int reconcileRuns = STUB.runs("payment.reconcile", shop.toString()).size();
        dispatcher.runDueNow();
        assertThat(STUB.runs("payment.reconcile", shop.toString())).hasSize(reconcileRuns);
        call(post("/api/v1/platform/tenants/" + shop + "/jobs/payment.reconcile/runs"), superAdmin, null).andExpect(jsonPath("$.code").value("JOB_PAUSED"));
        pusher.push();
        assertThat(STUB.pauses("payment.reconcile", shop.toString())).anySatisfy(c -> assertThat(c.body()).contains("eSewa API migration"));
        call(delete("/api/v1/platform/jobs/payment.reconcile/pause"), superAdmin, null);
        dispatcher.runDueNow();
        assertThat(STUB.runs("payment.reconcile", shop.toString())).hasSize(reconcileRuns + 1);
    }

    @Test
    void severalSchedulersRunEachDueJobOnceAndLostRunsAreClosed() throws Exception {
        dueNow(shop);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<?>> done = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            done.add(pool.submit(() -> {
                go.await();
                dispatcher.runDueNow();
                return null;
            }));
        }
        go.countDown();
        for (Future<?> f : done) {
            f.get();
        }
        pool.shutdown();
        for (String job : JOBS) {
            assertThat(STUB.runs(job, shop.toString())).as(job).hasSize(1);
        }
        // A run whose scheduler stopped mid-call is closed, and the job is not stuck.
        UUID lost = UUID.randomUUID();
        jdbc.sql("insert into job_runs (id, tenant_id, job_key, service, trigger, status, started_at) values (:id, :t, 'order.payment-deadlines', 'order-service', 'SCHEDULED', 'RUNNING', now() - interval '1 hour')")
                .param("id", lost).param("t", shop).update();
        jdbc.sql("update tenant_jobs set lease_until = now() - interval '1 second', next_run_at = now() where tenant_id = :t and job_key = 'order.payment-deadlines'")
                .param("t", shop).update();
        dispatcher.runDueNow();
        assertThat(jdbc.sql("select status from job_runs where id = :id").param("id", lost).query(String.class).single()).isEqualTo("ABANDONED");
        assertThat(STUB.runs("order.payment-deadlines", shop.toString())).hasSize(2);
    }

    // ---- helpers ----------------------------------------------------------------------------------------------

    private void marketplaces(Map<UUID, String> statuses) {
        StringBuilder data = new StringBuilder("[");
        statuses.forEach((id, st) -> data.append(data.length() > 1 ? "," : "").append("{\"tenantId\":\"").append(id)
                .append("\",\"slug\":\"m-").append(id.toString(), 0, 8).append("\",\"status\":\"").append(st).append("\"}"));
        STUB.marketplaces = ServicesStub.Reply.ok(data.append("]").toString());
    }

    private void dueNow(UUID tenant) {
        jdbc.sql("update tenant_jobs set next_run_at = now() - interval '1 second' where tenant_id = :t").param("t", tenant).update();
    }

    private List<String> jobKeys(UUID tenant) {
        return jdbc.sql("select job_key from tenant_jobs where tenant_id = :t order by job_key").param("t", tenant).query(String.class).list();
    }

    private long dueCount(UUID tenant) {
        return jdbc.sql("select count(*) from tenant_jobs where tenant_id = :t and next_run_at is not null").param("t", tenant).query(Long.class).single();
    }

    private Instant nextRun(UUID tenant, String job) {
        return jdbc.sql("select next_run_at from tenant_jobs where tenant_id = :t and job_key = :k").param("t", tenant).param("k", job)
                .query(Timestamp.class).single().toInstant();
    }

    private Map<String, Object> state(UUID tenant, String job) {
        return jdbc.sql("select * from tenant_jobs where tenant_id = :t and job_key = :k").param("t", tenant).param("k", job).query().singleRow();
    }

    private ResultActions call(MockHttpServletRequestBuilder request, String token, Object body) throws Exception {
        // Everything here is platform-level (the test library would otherwise send the test marketplace).
        request.header("Authorization", "Bearer " + token).header("X-Tenant-Id", "platform");
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(request);
    }

}
