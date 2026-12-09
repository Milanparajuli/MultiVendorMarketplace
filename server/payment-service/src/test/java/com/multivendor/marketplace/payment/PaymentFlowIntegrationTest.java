package com.multivendor.marketplace.payment;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.security.Role;
import com.multivendor.marketplace.shared.kernel.tenant.Feature;
import com.multivendor.marketplace.shared.test.TestTenant;
import com.multivendor.marketplace.payment.attempt.Reconciler;
import com.multivendor.marketplace.payment.client.OrderClient;
import com.multivendor.marketplace.payment.provider.PaymentProvider;
import com.multivendor.marketplace.payment.provider.ProviderEnvironment;
import com.multivendor.marketplace.payment.provider.ProviderHealth;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** eSewa and Khalti against a stub of their APIs: idempotency, ambiguity, outages, fallbacks, late payments, refunds. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(PaymentTestSupport.class)
class PaymentFlowIntegrationTest {

    static final ProviderStub STUB = new ProviderStub();
    static final String RETURN = "https://shop.himalbazaar.test/checkout/payment";
    static final String ESEWA_SECRET = "esewa-sandbox-secret-1";
    static final String KHALTI_SECRET = "khalti-test-secret-key-1";

    @DynamicPropertySource
    static void providers(DynamicPropertyRegistry registry) {
        registry.add("mvm.payment.esewa.test.status-url", () -> STUB.url() + "/esewa/status/");
        registry.add("mvm.payment.esewa.test.form-url", () -> "https://rc-epay.esewa.com.np/api/epay/main/v2/form");
        registry.add("mvm.payment.khalti.test.base-url", () -> STUB.url() + "/khalti/");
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
    Reconciler reconciler;
    @Autowired
    ProviderHealth health;
    @Autowired
    TestTenant testTenant;
    @MockitoBean
    OrderClient orders;

    final Map<UUID, OrderClient.PaymentTerms> terms = new ConcurrentHashMap<>();
    UUID customer;
    String customerToken;
    String adminToken;

    @BeforeEach
    void setUp() throws Exception {
        customer = UUID.randomUUID();
        customerToken = PaymentTestSupport.userToken(customer, Role.CUSTOMER);
        adminToken = PaymentTestSupport.userToken(UUID.randomUUID(), Role.ADMIN);
        given(orders.paymentTerms(any())).willAnswer(call -> {
            OrderClient.PaymentTerms t = terms.get(call.<UUID>getArgument(0));
            if (t == null) {
                throw new com.multivendor.marketplace.shared.kernel.error.BusinessException(PaymentErrorCode.ORDER_NOT_FOUND);
            }
            return ApiResponse.ok(t, "Order loaded.");
        });
        credentials(PaymentProvider.ESEWA, "EPAYTEST", ESEWA_SECRET);
        credentials(PaymentProvider.KHALTI, null, KHALTI_SECRET);
        health.succeeded(PaymentProvider.KHALTI, ProviderEnvironment.TEST);
        health.succeeded(PaymentProvider.ESEWA, ProviderEnvironment.TEST);
        STUB.khaltiInitiate = STUB::defaultInitiate;
    }

    // ---- eSewa ------------------------------------------------------------------------------------------------

    @Test
    void anEsewaPaymentIsCreditedExactlyOnceWhicheverPathConfirmsIt() throws Exception {
        UUID order = order("ESEWA", "8500.00");
        String key = UUID.randomUUID().toString();
        JsonNode started = data(start(customerToken, order, "ESEWA", key).andExpect(status().isCreated())
                .andExpect(header().string("Idempotent-Replayed", "false"))
                .andExpect(jsonPath("$.data.redirect.method").value("POST"))
                .andExpect(jsonPath("$.data.redirect.fields.total_amount").value("8500"))
                .andExpect(jsonPath("$.data.redirect.fields.success_url").value(RETURN))
                .andExpect(jsonPath("$.data.payment.status").value("INITIATED")));
        String id = started.at("/payment/id").asString();
        JsonNode fields = started.at("/redirect/fields");
        assertThat(fields.get("signature").asString()).isEqualTo(hmac(ESEWA_SECRET,
                "total_amount=8500,transaction_uuid=" + id + ",product_code=EPAYTEST"));

        // A retry with the same key returns the same payment; the same key for another request is refused.
        start(customerToken, order, "ESEWA", key).andExpect(status().isCreated()).andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.data.payment.id").value(id));
        start(customerToken, order, "KHALTI", key).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
        // A new key while it is open shows the same payment again rather than a second one.
        start(customerToken, order, "ESEWA", UUID.randomUUID().toString()).andExpect(jsonPath("$.data.payment.id").value(id));

        // eSewa sends the customer back; its status API confirms.
        STUB.esewa.put(id, ref -> ProviderStub.Reply.json(ProviderStub.esewaBody(ref, "EPAYTEST", "8500.0", "COMPLETE", "0007ZX9")));
        String data = esewaReturnData(ESEWA_SECRET, id, "8500.0", "COMPLETE", "0007ZX9");
        call(post("/api/v1/payments/esewa/return"), customerToken, Map.of("data", data)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PAID")).andExpect(jsonPath("$.data.confirming").value(false))
                .andExpect(jsonPath("$.data.providerTransactionId").value("0007ZX9"))
                .andExpect(jsonPath("$.message").value("Payment received."));

        // The return replayed, "check again", and the background check: no second credit.
        call(post("/api/v1/payments/esewa/return"), customerToken, Map.of("data", data)).andExpect(jsonPath("$.data.status").value("PAID"));
        call(post("/api/v1/payments/" + id + "/verify"), customerToken, null).andExpect(jsonPath("$.data.status").value("PAID"));
        jdbc.sql("update payment_attempts set next_check_at = now() where id = :id").param("id", UUID.fromString(id)).update();
        reconciler.runOnce();
        assertThat(balanceEvents(order)).isEqualTo(1);
        assertThat(paid(order)).isEqualByComparingTo("8500.00");
        // Nothing is left to pay now.
        start(customerToken, order, "ESEWA", UUID.randomUUID().toString()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NOTHING_TO_PAY"));
    }

    @Test
    void aForgedOrUnconfirmedReturnNeverMarksAPaymentPaid() throws Exception {
        UUID order = order("ESEWA", "2500.00");
        String id = paymentId(start(customerToken, order, "ESEWA", UUID.randomUUID().toString()));

        // Signed with the wrong key (or tampered with): refused and recorded.
        call(post("/api/v1/payments/esewa/return"), customerToken, Map.of("data", esewaReturnData("guessed-key", id, "2500.0", "COMPLETE", "X1")))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("PAYMENT_CALLBACK_INVALID"));
        assertThat(jdbc.sql("select count(*) from provider_callbacks where attempt_id = :a and signature_valid = false")
                .param("a", UUID.fromString(id)).query(Long.class).single()).isEqualTo(1);
        // Someone else's payment: not found.
        call(post("/api/v1/payments/esewa/return"), PaymentTestSupport.userToken(UUID.randomUUID(), Role.CUSTOMER),
                Map.of("data", esewaReturnData(ESEWA_SECRET, id, "2500.0", "COMPLETE", "X1"))).andExpect(status().isNotFound());

        // A genuine "COMPLETE" return while eSewa's status API still says PENDING: not paid yet, keep checking.
        STUB.esewa.put(id, ref -> ProviderStub.Reply.json(ProviderStub.esewaBody(ref, "EPAYTEST", "2500.0", "PENDING", null)));
        call(post("/api/v1/payments/esewa/return"), customerToken, Map.of("data", esewaReturnData(ESEWA_SECRET, id, "2500.0", "COMPLETE", "X1")))
                .andExpect(jsonPath("$.data.status").value("PENDING")).andExpect(jsonPath("$.data.confirming").value(true))
                .andExpect(jsonPath("$.message").value("Payment not confirmed yet. We will keep checking."));
        assertThat(balanceEvents(order)).isZero();
        assertThat(watched(id)).isTrue();
    }

    @Test
    void ambiguousOrUnreachableAnswersNeverCloseAPaymentAndLongUnclearOnesGoToFinance() throws Exception {
        UUID order = order("ESEWA", "1200.00");
        String id = paymentId(start(customerToken, order, "ESEWA", UUID.randomUUID().toString()));
        UUID attempt = UUID.fromString(id);

        // eSewa is down: nothing changes, the next check is scheduled.
        STUB.esewa.put(id, ref -> new ProviderStub.Reply(503, "<html>maintenance</html>", 0));
        call(post("/api/v1/payments/" + id + "/verify"), customerToken, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("INITIATED")).andExpect(jsonPath("$.data.confirming").value(true));
        // A timeout is just as inconclusive.
        STUB.esewa.put(id, ref -> new ProviderStub.Reply(200, ProviderStub.esewaBody(ref, "EPAYTEST", "1200.0", "COMPLETE", "LATE"), 3000));
        jdbc.sql("update payment_attempts set last_checked_at = null where id = :id").param("id", attempt).update();
        call(post("/api/v1/payments/" + id + "/verify"), customerToken, null).andExpect(jsonPath("$.data.status").value("INITIATED"));
        // An answer about another payment is not believed.
        STUB.esewa.put(id, ref -> ProviderStub.Reply.json(ProviderStub.esewaBody(UUID.randomUUID().toString(), "EPAYTEST", "1200.0", "COMPLETE", "Z")));
        jdbc.sql("update payment_attempts set last_checked_at = null where id = :id").param("id", attempt).update();
        call(post("/api/v1/payments/" + id + "/verify"), customerToken, null).andExpect(jsonPath("$.data.status").value("INITIATED"));

        // eSewa itself does not know: pending, flagged ambiguous; after 72 hours finance is asked to look.
        STUB.esewa.put(id, ref -> ProviderStub.Reply.json(ProviderStub.esewaBody(ref, "EPAYTEST", "1200.0", "AMBIGUOUS", null)));
        jdbc.sql("update payment_attempts set created_at = now() - interval '73 hours', next_check_at = now() where id = :id").param("id", attempt).update();
        reconciler.runOnce();
        Map<String, Object> row = jdbc.sql("select status, ambiguous, needs_review, next_check_at from payment_attempts where id = :id")
                .param("id", attempt).query().singleRow();
        assertThat(row.get("status")).isEqualTo("PENDING");
        assertThat(row.get("ambiguous")).isEqualTo(true);
        assertThat(row.get("needs_review")).isEqualTo(true);
        assertThat(row.get("next_check_at")).isNotNull();

        // Later eSewa settles it: credited by the background check, no customer action needed.
        STUB.esewa.put(id, ref -> ProviderStub.Reply.json(ProviderStub.esewaBody(ref, "EPAYTEST", "1200.0", "COMPLETE", "AMB-OK")));
        jdbc.sql("update payment_attempts set next_check_at = now() where id = :id").param("id", attempt).update();
        reconciler.runOnce();
        assertThat(attemptStatus(id)).isEqualTo("PAID");
        assertThat(paid(order)).isEqualByComparingTo("1200.00");
    }

    @Test
    void anExpiredPaymentThatWasPaidAfterAllIsStillCredited() throws Exception {
        UUID order = order("ESEWA", "900.00");
        String id = paymentId(start(customerToken, order, "ESEWA", UUID.randomUUID().toString()));
        jdbc.sql("update payment_attempts set expires_at = now() - interval '3 hours', watch_until = now() - interval '1 hour' where id = :id")
                .param("id", UUID.fromString(id)).update();
        call(post("/api/v1/payments/" + id + "/verify"), customerToken, null).andExpect(jsonPath("$.data.status").value("EXPIRED"));
        assertThat(watched(id)).isFalse();

        // Finance confirms with eSewa that it went through, and checks again.
        STUB.esewa.put(id, ref -> ProviderStub.Reply.json(ProviderStub.esewaBody(ref, "EPAYTEST", "900.0", "COMPLETE", "LATE-1")));
        String finance = PaymentTestSupport.userToken(UUID.randomUUID(), Role.FINANCE);
        call(post("/api/v1/admin/payments/" + id + "/recheck"), finance, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.payment.status").value("PAID")).andExpect(jsonPath("$.data.needsReview").value(true))
                .andExpect(jsonPath("$.data.history[*].toStatus").value(org.hamcrest.Matchers.hasItems("INITIATED", "EXPIRED", "PAID")));
        assertThat(paid(order)).isEqualByComparingTo("900.00");
        call(post("/api/v1/admin/payments/" + id + "/reviewed"), finance, Map.of("note", "Confirmed with eSewa support."))
                .andExpect(jsonPath("$.data.needsReview").value(false));
        // Customers cannot use staff tools.
        call(post("/api/v1/admin/payments/" + id + "/recheck"), customerToken, null).andExpect(status().isForbidden());
    }

    @Test
    void theSameProviderTransactionIsNeverCreditedTwice() throws Exception {
        UUID first = order("ESEWA", "500.00");
        UUID second = order("ESEWA", "500.00");
        String a = paymentId(start(customerToken, first, "ESEWA", UUID.randomUUID().toString()));
        String b = paymentId(start(customerToken, second, "ESEWA", UUID.randomUUID().toString()));
        STUB.esewa.put(a, ref -> ProviderStub.Reply.json(ProviderStub.esewaBody(ref, "EPAYTEST", "500.0", "COMPLETE", "DUP-1")));
        STUB.esewa.put(b, ref -> ProviderStub.Reply.json(ProviderStub.esewaBody(ref, "EPAYTEST", "500.0", "COMPLETE", "DUP-1")));
        call(post("/api/v1/payments/" + a + "/verify"), customerToken, null).andExpect(jsonPath("$.data.status").value("PAID"));
        call(post("/api/v1/payments/" + b + "/verify"), customerToken, null).andExpect(jsonPath("$.data.status").value("INITIATED"));
        assertThat(jdbc.sql("select needs_review from payment_attempts where id = :id").param("id", UUID.fromString(b)).query(Boolean.class).single()).isTrue();
        assertThat(balanceEvents(second)).isZero();
    }

    // ---- Khalti, outages and fallbacks ---------------------------------------------------------------------

    @Test
    void khaltiIsConfirmedOnlyByItsLookupAndAnUnexpectedAmountIsFlagged() throws Exception {
        UUID order = order("KHALTI", "1500.00");
        JsonNode started = data(start(customerToken, order, "KHALTI", UUID.randomUUID().toString()).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.redirect.method").value("GET")));
        String id = started.at("/payment/id").asString();
        String pidx = started.at("/redirect/url").asString().replaceAll(".*pidx=", "");
        assertThat(STUB.lastKhaltiAuthorization).isEqualTo("Key " + KHALTI_SECRET);
        assertThat(STUB.lastInitiateBody.get("body")).contains("\"amount\":150000", "\"purchase_order_id\":\"" + id + "\"",
                "\"website_url\":\"https://shop.himalbazaar.test\"");

        // The unsigned return says "Completed", but Khalti's lookup says "Pending": not paid yet.
        STUB.khaltiLookup.put(pidx, ProviderStub.Reply.json(ProviderStub.khaltiBody(pidx, "Pending", 150000, null)));
        call(post("/api/v1/payments/khalti/return"), customerToken, Map.of("pidx", pidx, "status", "Completed"))
                .andExpect(jsonPath("$.data.status").value("PENDING"));

        // Completed, but for a different amount: the money received is what counts, and finance is told.
        STUB.khaltiLookup.put(pidx, ProviderStub.Reply.json(ProviderStub.khaltiBody(pidx, "Completed", 100000, "KTX-9")));
        jdbc.sql("update payment_attempts set last_checked_at = null where id = :id").param("id", UUID.fromString(id)).update();
        call(post("/api/v1/payments/khalti/return"), customerToken, Map.of("pidx", pidx))
                .andExpect(jsonPath("$.data.status").value("PAID")).andExpect(jsonPath("$.data.paidAmount").value(1000.00));
        assertThat(paid(order)).isEqualByComparingTo("1000.00");
        assertThat(jdbc.sql("select review_reason from payment_attempts where id = :id").param("id", UUID.fromString(id)).query(String.class).single())
                .contains("Rs 1000.00 instead of Rs 1500.00");
        // A pidx that is not the caller's: not found.
        call(post("/api/v1/payments/khalti/return"), PaymentTestSupport.userToken(UUID.randomUUID(), Role.CUSTOMER), Map.of("pidx", pidx))
                .andExpect(status().isNotFound());
    }

    @Test
    void whenKhaltiIsDownCustomersAreOfferedEsewaInstead() throws Exception {
        STUB.khaltiInitiate = body -> new ProviderStub.Reply(502, "Bad gateway", 0);
        int before = STUB.initiateCalls.get();
        for (int i = 0; i < 3; i++) {
            UUID order = order("KHALTI", "700.00");
            start(customerToken, order, "KHALTI", UUID.randomUUID().toString()).andExpect(status().isServiceUnavailable());
            // It could not be started, so it cannot be paid, and the order is free for another attempt.
            assertThat(jdbc.sql("select status from payment_attempts where order_id = :o").param("o", order).query(String.class).single()).isEqualTo("FAILED");
        }
        // The circuit is open: Khalti is not called and is shown as unavailable; eSewa still works.
        UUID order = order("KHALTI", "700.00");
        start(customerToken, order, "KHALTI", UUID.randomUUID().toString()).andExpect(status().isServiceUnavailable());
        assertThat(STUB.initiateCalls.get() - before).isEqualTo(3);
        call(get("/api/v1/payments/methods"), customerToken, null)
                .andExpect(jsonPath("$.data[?(@.provider == 'KHALTI')].available").value(false))
                .andExpect(jsonPath("$.data[?(@.provider == 'ESEWA')].available").value(true));
        start(customerToken, order, "ESEWA", UUID.randomUUID().toString()).andExpect(status().isCreated());

        // A timeout while starting: Khalti may have created something, but the customer never got its page.
        health.succeeded(PaymentProvider.KHALTI, ProviderEnvironment.TEST);
        STUB.khaltiInitiate = body -> new ProviderStub.Reply(200, "{}", 3000);
        UUID slow = order("KHALTI", "700.00");
        start(customerToken, slow, "KHALTI", UUID.randomUUID().toString()).andExpect(status().isServiceUnavailable());
        assertThat(jdbc.sql("select count(*) from payment_attempts where order_id = :o and status = 'FAILED' and provider_reference is null")
                .param("o", slow).query(Long.class).single()).isEqualTo(1);

        // A rejected merchant key is the marketplace's problem, not Khalti's: no circuit, and finance is told.
        health.succeeded(PaymentProvider.KHALTI, ProviderEnvironment.TEST);
        STUB.khaltiInitiate = body -> new ProviderStub.Reply(401, "{\"detail\":\"Invalid token.\"}", 0);
        UUID badKey = order("KHALTI", "700.00");
        start(customerToken, badKey, "KHALTI", UUID.randomUUID().toString()).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("PAYMENT_METHOD_UNAVAILABLE"));
        assertThat(health.available(PaymentProvider.KHALTI, ProviderEnvironment.TEST)).isTrue();
    }

    @Test
    void anOpenPaymentIsReplacedOnlyWhenItCannotHaveBeenPaidAndIsWatchedAfterwards() throws Exception {
        UUID order = order("ESEWA", "3000.00");
        String esewaId = paymentId(start(customerToken, order, "ESEWA", UUID.randomUUID().toString()));

        // eSewa says it is pending: switching to Khalti now could charge twice.
        STUB.esewa.put(esewaId, ref -> ProviderStub.Reply.json(ProviderStub.esewaBody(ref, "EPAYTEST", "3000.0", "PENDING", null)));
        start(customerToken, order, "KHALTI", UUID.randomUUID().toString()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYMENT_IN_PROGRESS"));
        // eSewa cannot be reached and the payment is still within its time: same answer.
        STUB.esewa.put(esewaId, ref -> new ProviderStub.Reply(500, "oops", 0));
        start(customerToken, order, "KHALTI", UUID.randomUUID().toString()).andExpect(status().isConflict());
        health.succeeded(PaymentProvider.ESEWA, ProviderEnvironment.TEST);

        // eSewa has no payment for it: replaced by Khalti.
        STUB.esewa.remove(esewaId);
        start(customerToken, order, "KHALTI", UUID.randomUUID().toString()).andExpect(status().isCreated());
        assertThat(attemptStatus(esewaId)).isEqualTo("SUPERSEDED");
        assertThat(watched(esewaId)).isTrue();

        // The customer had paid eSewa after all: the background check credits it and flags the double payment.
        STUB.esewa.put(esewaId, ref -> ProviderStub.Reply.json(ProviderStub.esewaBody(ref, "EPAYTEST", "3000.0", "COMPLETE", "BOTH-1")));
        jdbc.sql("update payment_attempts set next_check_at = now() where id = :id").param("id", UUID.fromString(esewaId)).update();
        reconciler.runOnce();
        assertThat(attemptStatus(esewaId)).isEqualTo("PAID");
        assertThat(jdbc.sql("select review_reason from payment_attempts where id = :id").param("id", UUID.fromString(esewaId))
                .query(String.class).single()).contains("superseded");
        // Now a third attempt is refused: the order is paid.
        start(customerToken, order, "ESEWA", UUID.randomUUID().toString()).andExpect(status().isConflict());
    }

    @Test
    void manySimultaneousStartsCreateOnePayment() throws Exception {
        UUID order = order("ESEWA", "4000.00");
        String sharedKey = UUID.randomUUID().toString();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<int[]>> results = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            String key = i % 2 == 0 ? sharedKey : UUID.randomUUID().toString();
            results.add(pool.submit(() -> {
                go.await();
                var r = start(customerToken, order, "ESEWA", key).andReturn().getResponse();
                return new int[]{r.getStatus(), "true".equals(r.getHeader("Idempotent-Replayed")) ? 1 : 0};
            }));
        }
        go.countDown();
        Set<Integer> statuses = new HashSet<>();
        for (Future<int[]> f : results) {
            statuses.add(f.get()[0]);
        }
        pool.shutdown();
        assertThat(statuses).isSubsetOf(201, 409);
        assertThat(jdbc.sql("select count(*) from payment_attempts where order_id = :o").param("o", order).query(Long.class).single()).isEqualTo(1);
    }

    // ---- rules, plan, credentials, refunds -------------------------------------------------------------------

    @Test
    void onlyTheCustomersOwnPayableOnlineOrdersCanBePaid() throws Exception {
        UUID order = order("ESEWA", "1000.00");
        start(PaymentTestSupport.userToken(UUID.randomUUID(), Role.CUSTOMER), order, "ESEWA", UUID.randomUUID().toString())
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));
        start(customerToken, order("CASH_ON_DELIVERY", "1000.00"), "ESEWA", UUID.randomUUID().toString())
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("ONLINE_PAYMENT_NOT_OFFERED"));
        UUID cancelled = order("ESEWA", "1000.00");
        terms.put(cancelled, withStatus(terms.get(cancelled), "CANCELLED", null));
        start(customerToken, cancelled, "ESEWA", UUID.randomUUID().toString()).andExpect(jsonPath("$.code").value("ORDER_NOT_PAYABLE"));
        UUID late = order("ESEWA", "1000.00");
        terms.put(late, withStatus(terms.get(late), "PLACED", Instant.now().minusSeconds(60)));
        start(customerToken, late, "ESEWA", UUID.randomUUID().toString()).andExpect(jsonPath("$.code").value("ORDER_NOT_PAYABLE"));
        start(customerToken, order("KHALTI", "9.00"), "KHALTI", UUID.randomUUID().toString())
                .andExpect(jsonPath("$.code").value("AMOUNT_BELOW_PROVIDER_MINIMUM"));
        // Return addresses must be this marketplace's own pages.
        for (String url : List.of("https://evil.example/pay", "http://shop.himalbazaar.test/pay", RETURN + "?x=1", "javascript:alert(1)")) {
            call(post("/api/v1/payments").header("Idempotency-Key", UUID.randomUUID().toString()), customerToken,
                    Map.of("orderId", order, "provider", "ESEWA", "returnUrl", url))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("returnUrl"));
        }
        // No Idempotency-Key, no payment.
        call(post("/api/v1/payments"), customerToken, Map.of("orderId", order, "provider", "ESEWA", "returnUrl", RETURN))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("Idempotency-Key"));
        // Staff cannot pay on a customer's behalf, and nobody sees another customer's payments.
        String id = paymentId(start(customerToken, order, "ESEWA", UUID.randomUUID().toString()));
        call(get("/api/v1/payments/" + id), PaymentTestSupport.userToken(UUID.randomUUID(), Role.CUSTOMER), null).andExpect(status().isNotFound());
        call(get("/api/v1/payments/" + id), adminToken, null).andExpect(status().isForbidden());
    }

    @Test
    void thePlanDecidesWhichProvidersCanStartButPaymentsAlreadyMadeAreStillConfirmed() throws Exception {
        UUID order = order("KHALTI", "1500.00");
        String pidx = data(start(customerToken, order, "KHALTI", UUID.randomUUID().toString())).at("/redirect/url").asString().replaceAll(".*pidx=", "");
        testTenant.without(Feature.PAYMENT_KHALTI);
        start(customerToken, order("KHALTI", "1500.00"), "KHALTI", UUID.randomUUID().toString())
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FEATURE_NOT_IN_PLAN"));
        call(get("/api/v1/payments/methods"), customerToken, null).andExpect(jsonPath("$.data[*].provider").value(org.hamcrest.Matchers.not(
                org.hamcrest.Matchers.hasItem("KHALTI"))));
        STUB.khaltiLookup.put(pidx, ProviderStub.Reply.json(ProviderStub.khaltiBody(pidx, "Completed", 150000, "KTX-PLAN")));
        call(post("/api/v1/payments/khalti/return"), customerToken, Map.of("pidx", pidx)).andExpect(jsonPath("$.data.status").value("PAID"));
    }

    @Test
    void merchantSecretsAreEncryptedWriteOnlyAndOldVersionsStillVerifyTheirPayments() throws Exception {
        call(get("/api/v1/admin/payments/providers"), adminToken, null)
                .andExpect(jsonPath("$.data[0].secretHint").value(org.hamcrest.Matchers.startsWith("****")))
                .andExpect(content -> assertThat(content.getResponse().getContentAsString()).doesNotContain(ESEWA_SECRET, KHALTI_SECRET));
        assertThat(jdbc.sql("select count(*) from provider_credentials where secret_ciphertext like :s or secret_ciphertext like :k")
                .param("s", "%" + ESEWA_SECRET + "%").param("k", "%" + KHALTI_SECRET + "%").query(Long.class).single()).isZero();
        assertThat(jdbc.sql("select count(*) from provider_credentials where provider = 'ESEWA' and active").query(Long.class).single()).isEqualTo(1);

        // Started with the current key; then the key is replaced. eSewa's return is still checked against the old one.
        UUID order = order("ESEWA", "600.00");
        String id = paymentId(start(customerToken, order, "ESEWA", UUID.randomUUID().toString()));
        credentials(PaymentProvider.ESEWA, "EPAYTEST", "esewa-rotated-secret-2");
        STUB.esewa.put(id, ref -> ProviderStub.Reply.json(ProviderStub.esewaBody(ref, "EPAYTEST", "600.0", "COMPLETE", "ROT-1")));
        call(post("/api/v1/payments/esewa/return"), customerToken, Map.of("data", esewaReturnData(ESEWA_SECRET, id, "600.0", "COMPLETE", "ROT-1")))
                .andExpect(jsonPath("$.data.status").value("PAID"));
        // New payments are signed with the new key.
        JsonNode next = data(start(customerToken, order("ESEWA", "700.00"), "ESEWA", UUID.randomUUID().toString()));
        assertThat(next.at("/redirect/fields/signature").asString()).isEqualTo(hmac("esewa-rotated-secret-2",
                "total_amount=700,transaction_uuid=" + next.at("/payment/id").asString() + ",product_code=EPAYTEST"));

        // Only administrators manage credentials; eSewa needs its product code.
        call(put("/api/v1/admin/payments/providers/ESEWA"), PaymentTestSupport.userToken(UUID.randomUUID(), Role.FINANCE),
                Map.of("environment", "TEST", "merchantCode", "X", "secretKey", "abcdefgh123")).andExpect(status().isForbidden());
        call(put("/api/v1/admin/payments/providers/ESEWA"), adminToken, Map.of("environment", "TEST", "secretKey", "abcdefgh123"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("merchantCode"));
    }

    @Test
    void refundsNeedASecondPersonAndNeverExceedWhatWasReceived() throws Exception {
        UUID order = order("ESEWA", "2000.00");
        String id = paymentId(start(customerToken, order, "ESEWA", UUID.randomUUID().toString()));
        STUB.esewa.put(id, ref -> ProviderStub.Reply.json(ProviderStub.esewaBody(ref, "EPAYTEST", "2000.0", "COMPLETE", "RF-1")));
        call(post("/api/v1/payments/" + id + "/verify"), customerToken, null).andExpect(jsonPath("$.data.status").value("PAID"));

        UUID sita = UUID.randomUUID();
        String financeA = PaymentTestSupport.userToken(sita, Role.FINANCE);
        String financeB = PaymentTestSupport.userToken(UUID.randomUUID(), Role.FINANCE);
        String key = UUID.randomUUID().toString();
        Map<String, Object> body = Map.of("paymentId", id, "amount", "1500.00", "reason", "Store rejected the order part.", "providerReference", "ESW-RF-77");
        String refund = data(call(post("/api/v1/admin/payments/refunds").header("Idempotency-Key", key), financeA, body)
                .andExpect(status().isCreated())).get("id").asString();
        call(post("/api/v1/admin/payments/refunds").header("Idempotency-Key", key), financeA, body)
                .andExpect(header().string("Idempotent-Replayed", "true")).andExpect(jsonPath("$.data.id").value(refund));
        call(post("/api/v1/admin/payments/refunds").header("Idempotency-Key", UUID.randomUUID().toString()), financeA,
                Map.of("paymentId", id, "amount", "600.00", "reason", "Second refund attempt.", "providerReference", "ESW-RF-78"))
                .andExpect(status().isCreated());

        call(post("/api/v1/admin/payments/refunds/" + refund + "/approve"), financeA, null)
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("REFUND_SAME_PERSON"));
        call(post("/api/v1/admin/payments/refunds/" + refund + "/approve"), financeB, null).andExpect(jsonPath("$.data.status").value("APPROVED"));
        call(post("/api/v1/admin/payments/refunds/" + refund + "/approve"), financeB, null).andExpect(jsonPath("$.code").value("REFUND_ALREADY_DECIDED"));
        assertThat(jdbc.sql("select refunded from order_balances where order_id = :o").param("o", order).query(BigDecimal.class).single())
                .isEqualByComparingTo("1500.00");

        // The second one would take more than was received.
        String second = jdbc.sql("select id::text from refunds where provider_reference = 'ESW-RF-78'").query(String.class).single();
        call(post("/api/v1/admin/payments/refunds/" + second + "/approve"), financeB, null)
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("REFUND_EXCEEDS_PAID"));
        assertThat(balanceEvents(order)).isEqualTo(2);
    }

    // ---- helpers ----------------------------------------------------------------------------------------------

    private void credentials(PaymentProvider provider, String merchantCode, String secret) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("environment", "TEST", "secretKey", secret));
        if (merchantCode != null) {
            body.put("merchantCode", merchantCode);
        }
        call(put("/api/v1/admin/payments/providers/" + provider), adminToken, body).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.secretHint").value("****" + secret.substring(secret.length() - 4)));
    }

    private UUID order(String method, String total) {
        UUID id = UUID.randomUUID();
        BigDecimal t = new BigDecimal(total);
        terms.put(id, new OrderClient.PaymentTerms(id, "HB-" + id.toString().substring(0, 8), customer, "PLACED", method, t,
                BigDecimal.ZERO, BigDecimal.ZERO, t, Instant.now().plusSeconds(86_400)));
        return id;
    }

    private static OrderClient.PaymentTerms withStatus(OrderClient.PaymentTerms t, String status, Instant due) {
        return new OrderClient.PaymentTerms(t.orderId(), t.orderNumber(), t.customerId(), status, t.paymentMethod(), t.totalPayable(),
                t.verifiedPaid(), t.refunded(), t.balanceDue(), due);
    }

    private ResultActions start(String token, UUID order, String provider, String key) throws Exception {
        return call(post("/api/v1/payments").header("Idempotency-Key", key), token,
                Map.of("orderId", order, "provider", provider, "returnUrl", RETURN));
    }

    private String paymentId(ResultActions started) throws Exception {
        return data(started.andExpect(status().isCreated())).at("/payment/id").asString();
    }

    private static String esewaReturnData(String secret, String ref, String total, String status, String code) throws Exception {
        String names = "transaction_code,status,total_amount,transaction_uuid,product_code,signed_field_names";
        String message = "transaction_code=" + code + ",status=" + status + ",total_amount=" + total + ",transaction_uuid=" + ref
                + ",product_code=EPAYTEST,signed_field_names=" + names;
        String body = "{\"transaction_code\":\"" + code + "\",\"status\":\"" + status + "\",\"total_amount\":" + total
                + ",\"transaction_uuid\":\"" + ref + "\",\"product_code\":\"EPAYTEST\",\"signed_field_names\":\"" + names
                + "\",\"signature\":\"" + hmac(secret, message) + "\"}";
        return Base64.getEncoder().encodeToString(body.getBytes(StandardCharsets.UTF_8));
    }

    static String hmac(String secret, String message) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return Base64.getEncoder().encodeToString(mac.doFinal(message.getBytes(StandardCharsets.UTF_8)));
    }

    private long balanceEvents(UUID order) {
        return jdbc.sql("select count(*) from outbox_events where event_type = 'payment.balance-changed' and aggregate_id = :o")
                .param("o", order.toString()).query(Long.class).single();
    }

    private BigDecimal paid(UUID order) {
        return jdbc.sql("select verified_paid from order_balances where order_id = :o").param("o", order).query(BigDecimal.class).single();
    }

    private String attemptStatus(String id) {
        return jdbc.sql("select status from payment_attempts where id = :id").param("id", UUID.fromString(id)).query(String.class).single();
    }

    /** Whether the background check will still look at this payment. */
    private boolean watched(String id) {
        return jdbc.sql("select next_check_at is not null from payment_attempts where id = :id").param("id", UUID.fromString(id))
                .query(Boolean.class).single();
    }

    private ResultActions call(MockHttpServletRequestBuilder request, String token, Object body) throws Exception {
        request.header("Authorization", "Bearer " + token);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(request);
    }

    private JsonNode data(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString()).get("data");
    }
}
