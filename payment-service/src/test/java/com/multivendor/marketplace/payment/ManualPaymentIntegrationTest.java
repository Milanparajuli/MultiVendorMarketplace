package com.multivendor.marketplace.payment;

import com.multivendor.marketplace.payment.client.OrderClient;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.error.SimpleErrorCode;
import com.multivendor.marketplace.shared.kernel.security.Role;
import com.multivendor.marketplace.shared.kernel.tenant.Feature;
import com.multivendor.marketplace.shared.test.TestTenant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Bank transfers, QR payments and cash on delivery: reported or recorded, verified by someone else, then counted. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(PaymentTestSupport.class)
class ManualPaymentIntegrationTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    JsonMapper json;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    TestTenant testTenant;
    @Autowired
    com.multivendor.marketplace.payment.refund.RefundService refunds;
    @MockitoBean
    OrderClient orders;

    final Map<UUID, OrderClient.PaymentTerms> terms = new ConcurrentHashMap<>();
    UUID customer;
    String customerToken;
    String adminToken;
    final UUID sita = UUID.randomUUID();
    final String financeA = PaymentTestSupport.userToken(sita, Role.FINANCE);
    final String financeB = PaymentTestSupport.userToken(UUID.randomUUID(), Role.FINANCE);

    @BeforeEach
    void setUp() throws Exception {
        customer = UUID.randomUUID();
        customerToken = PaymentTestSupport.userToken(customer, Role.CUSTOMER);
        adminToken = PaymentTestSupport.userToken(UUID.randomUUID(), Role.ADMIN);
        given(orders.paymentTerms(any())).willAnswer(call -> {
            OrderClient.PaymentTerms t = terms.get(call.<UUID>getArgument(0));
            if (t == null) {
                throw new BusinessException(PaymentErrorCode.ORDER_NOT_FOUND);
            }
            return ApiResponse.ok(t, "Order loaded.");
        });
        given(orders.holdForVerification(any())).willAnswer(call -> ApiResponse.ok(terms.get(call.<UUID>getArgument(0)), "Held."));
        call(put("/api/v1/admin/payments/instructions/BANK_TRANSFER"), adminToken,
                Map.of("accountName", "Himal Bazaar Pvt Ltd", "bankName", "Nabil Bank", "accountNumber", "0101017500123", "branch", "Teku"))
                .andExpect(status().isOk());
    }

    @Test
    void aReportedBankTransferCountsOnlyOnceSomeoneElseVerifiesIt() throws Exception {
        UUID order = order("BANK_TRANSFER", "2500.00");
        String ref = "FT26343" + order.toString().substring(0, 6).toUpperCase();

        // Where to pay.
        call(get("/api/v1/payments/manual/instructions"), customerToken, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].method").value("BANK_TRANSFER"))
                .andExpect(jsonPath("$.data[0].accountNumber").value("0101017500123"));

        // Reported: waiting to be checked, the order held, nothing counted yet. A retry returns the same report.
        String key = UUID.randomUUID().toString();
        Map<String, Object> transfer = body(order, "BANK_TRANSFER", "2500.00", ref);
        JsonNode reported = data(call(post("/api/v1/payments/manual").header("Idempotency-Key", key), customerToken, transfer)
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.status").value("SUBMITTED")));
        call(post("/api/v1/payments/manual").header("Idempotency-Key", key), customerToken, transfer).andExpect(status().isCreated())
                .andExpect(header().string("Idempotent-Replayed", "true")).andExpect(jsonPath("$.data.id").value(reported.get("id").asString()));
        verify(orders, times(1)).holdForVerification(order);
        assertThat(balance(order)).isNull();

        // The same reference again, written differently, even for another order: refused.
        UUID other = order("BANK_TRANSFER", "1000.00");
        report(customerToken, UUID.randomUUID().toString(), other, "BANK_TRANSFER", "1000.00",
                ref.substring(0, 2).toLowerCase() + "-" + ref.substring(2))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYMENT_REFERENCE_TAKEN"));

        // Verified by finance with what reached the account (it may differ from what was reported).
        String id = reported.get("id").asString();
        call(post("/api/v1/admin/payments/manual/" + id + "/verify"), customerToken, Map.of("amount", "2500.00")).andExpect(status().isForbidden());
        call(get("/api/v1/admin/payments/manual?status=SUBMITTED&orderId=" + order), financeA, null)
                .andExpect(jsonPath("$.data.content[0].reference").value(ref));
        call(post("/api/v1/admin/payments/manual/" + id + "/verify"), financeA, Map.of("amount", "2400.00", "note", "Bank charged Rs 100"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("VERIFIED"))
                .andExpect(jsonPath("$.data.verifiedAmount").value(2400.00));
        assertThat(balance(order)).isEqualByComparingTo("2400.00");
        assertThat(balanceEvents(order)).isEqualTo(1);
        // The customer is told, with what was actually credited.
        assertThat(jdbc.sql("select payload ->> 'status' || ' ' || (payload ->> 'amount') from outbox_events where event_type = 'payment.manual-payment-decided' and aggregate_id = :id")
                .param("id", id).query(String.class).single()).isEqualTo("VERIFIED 2400.00");
        call(post("/api/v1/admin/payments/manual/" + id + "/reject"), financeB, Map.of("reason", "Changed my mind"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYMENT_ALREADY_DECIDED"));
        call(get("/api/v1/payments/manual?orderId=" + order), customerToken, null).andExpect(jsonPath("$.data[0].status").value("VERIFIED"));
        call(get("/api/v1/payments/manual?orderId=" + order), PaymentTestSupport.userToken(UUID.randomUUID(), Role.CUSTOMER), null)
                .andExpect(jsonPath("$.data.length()").value(0));

        // Refunded like any payment: by two people, never more than it brought in.
        call(post("/api/v1/admin/payments/refunds").header("Idempotency-Key", UUID.randomUUID().toString()), financeA,
                Map.of("paymentId", id, "amount", "2000.00", "reason", "Item out of stock", "providerReference", "NABIL-RF-1"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.paymentId").value(id));
        String refundId = data(call(post("/api/v1/admin/payments/refunds").header("Idempotency-Key", UUID.randomUUID().toString()), financeA,
                Map.of("paymentId", id, "amount", "400.00", "reason", "Damaged on arrival", "providerReference", "NABIL-RF-2"))).get("id").asString();
        call(post("/api/v1/admin/payments/refunds/" + refundId + "/approve"), financeA, null).andExpect(jsonPath("$.code").value("REFUND_SAME_PERSON"));
        call(post("/api/v1/admin/payments/refunds/" + refundId + "/approve"), financeB, null).andExpect(status().isOk());
        assertThat(jdbc.sql("select refunded from order_balances where order_id = :o").param("o", order).query(BigDecimal.class).single())
                .isEqualByComparingTo("400.00");
        // Accounting hears of each receipt and refund once, with the channel and reference it books them by.
        assertThat(jdbc.sql("""
                select event_type || ' ' || (payload ->> 'channel') || ' ' || (payload ->> 'amount') || ' ' || (payload ->> 'reference')
                from outbox_events where event_type in ('payment.received', 'payment.refunded') and payload ->> 'orderId' = :o
                order by event_type""").param("o", order.toString()).query(String.class).list())
                .containsExactly("payment.received BANK_TRANSFER 2400.00 " + ref, "payment.refunded BANK_TRANSFER 400.00 NABIL-RF-2");
        call(post("/api/v1/admin/payments/refunds").header("Idempotency-Key", UUID.randomUUID().toString()), financeA,
                Map.of("paymentId", id, "amount", "2100.00", "reason", "Too much refund", "providerReference", "NABIL-RF-3"))
                .andExpect(jsonPath("$.code").value("REFUND_EXCEEDS_PAID"));
    }

    @Test
    void reportsThatCannotBeRightAreRefusedAndRejectedOnesShowTheReason() throws Exception {
        UUID order = order("BANK_TRANSFER", "2500.00");
        // Not the customer's order, another method, a cancelled order, a future payment, nothing left to pay.
        report(PaymentTestSupport.userToken(UUID.randomUUID(), Role.CUSTOMER), UUID.randomUUID().toString(), order, "BANK_TRANSFER", "2500.00", "REF-A-0001")
                .andExpect(status().isNotFound());
        report(customerToken, UUID.randomUUID().toString(), order, "QR", "2500.00", "REF-A-0002").andExpect(jsonPath("$.code").value("METHOD_NOT_SET_UP"));
        UUID qrOrder = order("QR", "2500.00");
        report(customerToken, UUID.randomUUID().toString(), qrOrder, "BANK_TRANSFER", "2500.00", "REF-A-0003")
                .andExpect(jsonPath("$.code").value("WRONG_PAYMENT_METHOD"));
        report(customerToken, UUID.randomUUID().toString(), order, "CASH_ON_DELIVERY", "2500.00", "REF-A-0004").andExpect(status().isBadRequest());
        Map<String, Object> future = body(order, "BANK_TRANSFER", "2500.00", "REF-A-0005");
        future.put("paidAt", Instant.now().plusSeconds(86_400).toString());
        call(post("/api/v1/payments/manual").header("Idempotency-Key", UUID.randomUUID().toString()), customerToken, future)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("paidAt"));
        Map<String, Object> insecure = body(order, "BANK_TRANSFER", "2500.00", "REF-A-0006");
        insecure.put("proofUrl", "http://example.com/receipt.png");
        call(post("/api/v1/payments/manual").header("Idempotency-Key", UUID.randomUUID().toString()), customerToken, insecure)
                .andExpect(status().isBadRequest());
        terms.put(qrOrder, withStatus(terms.get(qrOrder), "CANCELLED"));

        // order-service says it is too late (deadline passed, stock gone): refused with its reason, nothing saved.
        UUID late = order("BANK_TRANSFER", "900.00");
        given(orders.holdForVerification(late)).willThrow(new BusinessException(new SimpleErrorCode("PAYMENT_DEADLINE_PASSED", HttpStatus.CONFLICT,
                "The time to pay for this order has passed."), "The time to pay for this order has passed.", List.of()));
        report(customerToken, UUID.randomUUID().toString(), late, "BANK_TRANSFER", "900.00", "REF-LATE-1")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYMENT_DEADLINE_PASSED"));
        assertThat(jdbc.sql("select count(*) from manual_payments where order_id = :o").param("o", late).query(Long.class).single()).isZero();

        // The plan no longer offers bank transfers: customers cannot report one.
        testTenant.without(Feature.PAYMENT_BANK_TRANSFER);
        report(customerToken, UUID.randomUUID().toString(), order, "BANK_TRANSFER", "2500.00", "REF-A-0007")
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FEATURE_NOT_IN_PLAN"));
        call(get("/api/v1/payments/manual/instructions"), customerToken, null).andExpect(jsonPath("$.data.length()").value(0));
        testTenant.reset();

        // At most three reports wait per order.
        String first = null;
        for (int i = 1; i <= 3; i++) {
            String id = data(report(customerToken, UUID.randomUUID().toString(), order, "BANK_TRANSFER", "800.00", "PART-" + i + "-" + order.toString().substring(0, 6))
                    .andExpect(status().isCreated())).get("id").asString();
            first = first == null ? id : first;
        }
        report(customerToken, UUID.randomUUID().toString(), order, "BANK_TRANSFER", "100.00", "PART-4-" + order.toString().substring(0, 6))
                .andExpect(jsonPath("$.code").value("TOO_MANY_PAYMENT_REPORTS"));

        // Rejected: the customer sees why, nothing is credited, and the reference may be reported again (e.g. a typo fixed).
        call(post("/api/v1/admin/payments/manual/" + first + "/reject"), financeA, Map.of("reason", "No transfer with this reference reached our account."))
                .andExpect(jsonPath("$.data.status").value("REJECTED"));
        call(get("/api/v1/payments/manual?orderId=" + order), customerToken, null)
                .andExpect(jsonPath("$.data[?(@.id == '" + first + "')].decisionNote").value(org.hamcrest.Matchers.hasItem(
                        "No transfer with this reference reached our account.")));
        assertThat(balance(order)).isNull();
        report(customerToken, UUID.randomUUID().toString(), order, "BANK_TRANSFER", "800.00", "PART-1-" + order.toString().substring(0, 6))
                .andExpect(status().isCreated());
    }

    @Test
    void cashCollectedOnDeliveryIsRecordedByOneAndVerifiedByAnotherOnAnyPlan() throws Exception {
        // A cash-only marketplace: no online payments in the plan.
        testTenant.without(Feature.PAYMENTS);
        UUID order = order("CASH_ON_DELIVERY", "3200.00");
        Map<String, Object> cash = body(order, "CASH_ON_DELIVERY", "3200.00", "RCPT-" + order.toString().substring(0, 8));
        cash.put("payerName", "Courier: Pathao, rider Hari");
        // Customers cannot claim they paid cash; staff record what the courier handed over.
        call(post("/api/v1/payments/manual").header("Idempotency-Key", UUID.randomUUID().toString()), customerToken, cash)
                .andExpect(status().isBadRequest());
        String id = data(call(post("/api/v1/admin/payments/manual").header("Idempotency-Key", UUID.randomUUID().toString()), financeA, cash)
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.recordedByStaff").value(true))).get("id").asString();
        verify(orders, never()).holdForVerification(order);

        // Not by whoever recorded it, nor by the customer (even with a finance role).
        call(post("/api/v1/admin/payments/manual/" + id + "/verify"), financeA, Map.of("amount", "3200.00"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("VERIFY_SAME_PERSON"));
        call(post("/api/v1/admin/payments/manual/" + id + "/verify"), PaymentTestSupport.userToken(customer, Role.FINANCE), Map.of("amount", "3200.00"))
                .andExpect(jsonPath("$.code").value("VERIFY_SAME_PERSON"));
        call(post("/api/v1/admin/payments/manual/" + id + "/verify"), financeB, Map.of("amount", "3200.00")).andExpect(status().isOk());
        assertThat(balance(order)).isEqualByComparingTo("3200.00");

        // The same receipt cannot be recorded twice; and a cash refund works without online payments.
        call(post("/api/v1/admin/payments/manual").header("Idempotency-Key", UUID.randomUUID().toString()), financeB, cash)
                .andExpect(jsonPath("$.code").value("PAYMENT_REFERENCE_TAKEN"));
        call(post("/api/v1/admin/payments/refunds").header("Idempotency-Key", UUID.randomUUID().toString()), financeA,
                Map.of("paymentId", id, "amount", "200.00", "reason", "One item returned", "providerReference", "CASH-RF-1"))
                .andExpect(jsonPath("$.code").value("REFUND_SOURCE_REQUIRED"));
        call(post("/api/v1/admin/payments/refunds").header("Idempotency-Key", UUID.randomUUID().toString()), financeA,
                Map.of("paymentId", id, "amount", "200.00", "reason", "One item returned", "providerReference", "CASH-RF-1",
                        "paidFrom", "BANK_TRANSFER"))
                .andExpect(status().isCreated());

        // The order now costs 2,500 of the 3,200 received: 200 is already recorded, so 500 is listed, and only once.
        refunds.due(order, new BigDecimal("2500.00"), "Returned items were received.");
        refunds.due(order, new BigDecimal("2500.00"), "Returned items were received.");
        JsonNode due = data(call(get("/api/v1/admin/payments/refunds/due"), financeA, null).andExpect(status().isOk()));
        List<JsonNode> mine = due.valueStream().filter(r -> r.get("orderId").asString().equals(order.toString())).toList();
        assertThat(mine).hasSize(1);
        assertThat(mine.getFirst().get("amount").decimalValue()).isEqualByComparingTo("500.00");
        String dueId = mine.getFirst().get("id").asString();
        call(post("/api/v1/admin/payments/refunds/" + dueId + "/approve"), financeB, null)
                .andExpect(jsonPath("$.code").value("REFUND_ALREADY_DECIDED"));
        String sent = "/api/v1/admin/payments/refunds/" + dueId + "/sent";
        call(post(sent), financeA, Map.of("providerReference", "NABIL-RF-9")).andExpect(jsonPath("$.code").value("REFUND_SOURCE_REQUIRED"));
        call(post(sent), financeA, Map.of("providerReference", "NABIL-RF-9", "paidFrom", "BANK_TRANSFER"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("REQUESTED"));
        call(post("/api/v1/admin/payments/refunds/" + dueId + "/approve"), financeA, null).andExpect(jsonPath("$.code").value("REFUND_SAME_PERSON"));
        call(post("/api/v1/admin/payments/refunds/" + dueId + "/approve"), financeB, null).andExpect(status().isOk());
        // Booked against the bank it left from, not the cash with riders.
        assertThat(jdbc.sql("select payload ->> 'channel' from outbox_events where event_type = 'payment.refunded' and payload ->> 'orderId' = :o")
                .param("o", order.toString()).query(String.class).list()).containsExactly("BANK_TRANSFER");
        // Online-payment admin screens stay off on this plan.
        call(get("/api/v1/admin/payments/providers"), adminToken, null).andExpect(jsonPath("$.code").value("FEATURE_NOT_IN_PLAN"));
    }

    @Test
    void adminsUploadSeveralNamedQrCodesAndCustomersSayWhichOneTheyPaid() throws Exception {
        String qr = "/api/v1/admin/payments/qr-codes";
        jdbc.sql("update payment_qr_codes set deleted_at = now(), active = false where deleted_at is null").update();   // leftovers
        call(put("/api/v1/admin/payments/instructions/QR"), financeA, Map.of("accountName", "Himal Bazaar")).andExpect(status().isForbidden());
        call(put("/api/v1/admin/payments/instructions/BANK_TRANSFER"), adminToken, Map.of("accountName", "Himal Bazaar"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("bankName"));
        call(put("/api/v1/admin/payments/instructions/CASH_ON_DELIVERY"), adminToken, Map.of("accountName", "Himal Bazaar"))
                .andExpect(status().isBadRequest());
        // QR set up without a code: not offered yet, and a QR report is refused.
        call(put("/api/v1/admin/payments/instructions/QR"), adminToken, Map.of("accountName", "Himal Bazaar", "note", "Any code works"))
                .andExpect(status().isOk());
        call(get("/api/v1/payments/manual/instructions"), customerToken, null)
                .andExpect(jsonPath("$.data[?(@.method == 'QR')]").isEmpty());
        UUID qrOrder = order("QR", "900.00");
        report(customerToken, UUID.randomUUID().toString(), qrOrder, "QR", "900.00", "QR-T-0001")
                .andExpect(jsonPath("$.code").value("METHOD_NOT_SET_UP"));

        // Uploads: only pictures, only by admins, names unique.
        mvc.perform(upload(qr, "Fonepay NIC Asia", PNG).header("Authorization", "Bearer " + financeA)).andExpect(status().isForbidden());
        mvc.perform(upload(qr, "Fake", "<svg onload=alert(1)>".getBytes()).header("Authorization", "Bearer " + adminToken))
                .andExpect(jsonPath("$.code").value("QR_IMAGE_INVALID"));
        String nic = data(mvc.perform(upload(qr, "Fonepay NIC Asia", PNG).header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.uploaded").value(true))).get("id").asString();
        String esewa = data(mvc.perform(upload(qr, "eSewa", JPEG).header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isCreated())).get("id").asString();
        mvc.perform(upload(qr, "esewa", PNG).header("Authorization", "Bearer " + adminToken)).andExpect(jsonPath("$.code").value("QR_CODE_NAME_TAKEN"));

        // Customers see both, in order; the picture is public and served as it was uploaded.
        call(get("/api/v1/payments/manual/instructions"), customerToken, null)
                .andExpect(jsonPath("$.data[?(@.method == 'QR')].qrCodes[0].name").value("Fonepay NIC Asia"))
                .andExpect(jsonPath("$.data[?(@.method == 'QR')].qrCodes[1].name").value("eSewa"));
        mvc.perform(get("/api/v1/payments/qr-codes/" + nic + "/image")).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/png")).andExpect(content().bytes(PNG));
        // The picture is a file in the uploads folder; the database holds only its path.
        String path = jdbc.sql("select image_path from payment_qr_codes where id = :id").param("id", UUID.fromString(nic)).query(String.class).single();
        assertThat(path).matches("qr-codes/[0-9a-f-]{36}/" + nic + "-[0-9]+\\.png");
        assertThat(java.nio.file.Files.readAllBytes(java.nio.file.Path.of("target/test-uploads", path))).isEqualTo(PNG);

        // One stops scanning: switched off, customers no longer see it, and it cannot be chosen.
        call(patch(qr + "/" + nic), adminToken, Map.of("active", false)).andExpect(jsonPath("$.data.active").value(false));
        call(get("/api/v1/payments/manual/instructions"), customerToken, null)
                .andExpect(jsonPath("$.data[?(@.method == 'QR')].qrCodes.length()").value(1));
        mvc.perform(get("/api/v1/payments/qr-codes/" + nic + "/image")).andExpect(status().isNotFound());
        Map<String, Object> viaNic = body(qrOrder, "QR", "900.00", "QR-T-0002");
        viaNic.put("qrCodeId", nic);
        call(post("/api/v1/payments/manual").header("Idempotency-Key", UUID.randomUUID().toString()), customerToken, viaNic)
                .andExpect(jsonPath("$.code").value("QR_CODE_NOT_FOUND"));
        Map<String, Object> viaEsewa = body(qrOrder, "QR", "900.00", "QR-T-0003");
        viaEsewa.put("qrCodeId", esewa);
        call(post("/api/v1/payments/manual").header("Idempotency-Key", UUID.randomUUID().toString()), customerToken, viaEsewa)
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.qrCodeName").value("eSewa"));

        // Removed: hidden (kept for the record); the admin list no longer shows it.
        call(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(qr + "/" + nic), adminToken, null).andExpect(status().isOk());
        call(get(qr), adminToken, null).andExpect(jsonPath("$.data.length()").value(1));
        assertThat(jdbc.sql("select count(*) from payment_qr_codes where id = :id and deleted_at is not null")
                .param("id", UUID.fromString(nic)).query(Long.class).single()).isEqualTo(1);

        // Turned off: no longer offered (payments already reported are still checked).
        call(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/v1/admin/payments/instructions/QR"), adminToken, null)
                .andExpect(status().isOk());
        call(get("/api/v1/payments/manual/instructions"), customerToken, null).andExpect(jsonPath("$.data[?(@.method == 'QR')]").isEmpty());
    }

    @Test
    void collectionsShowTodaysCashOnDeliveryApartFromOnlineMoney() throws Exception {
        String url = "/api/v1/admin/payments/collections";
        call(get(url), customerToken, null).andExpect(status().isForbidden());
        JsonNode before = data(call(get(url), financeA, null).andExpect(status().isOk())).get("todayTotals");

        // Cash a courier handed over: recorded by one person, counted once another verifies it.
        UUID codOrder = order("CASH_ON_DELIVERY", "1500.00");
        Map<String, Object> cash = body(codOrder, "CASH_ON_DELIVERY", "1500.00", "CASH-COL-" + UUID.randomUUID().toString().substring(0, 6));
        String cashId = data(call(post("/api/v1/admin/payments/manual").header("Idempotency-Key", UUID.randomUUID().toString()), financeA, cash)
                .andExpect(status().isCreated())).get("id").asString();
        JsonNode waiting = data(call(get(url), financeA, null)).get("todayTotals");
        assertThat(waiting.get("cashWaiting").decimalValue().subtract(before.get("cashWaiting").decimalValue())).isEqualByComparingTo("1500.00");
        assertThat(waiting.get("total").decimalValue()).isEqualByComparingTo(before.get("total").decimalValue());
        call(post("/api/v1/admin/payments/manual/" + cashId + "/verify"), financeB, Map.of("amount", "1500.00")).andExpect(status().isOk());

        // A transfer reported by the customer and verified: online.
        UUID bankOrder = order("BANK_TRANSFER", "700.00");
        call(put("/api/v1/admin/payments/instructions/BANK_TRANSFER"), adminToken,
                Map.of("accountName", "Himal Bazaar", "bankName", "Nabil Bank", "accountNumber", "0101017500123")).andExpect(status().isOk());
        String transferId = data(report(customerToken, UUID.randomUUID().toString(), bankOrder, "BANK_TRANSFER", "700.00",
                "NB-COL-" + UUID.randomUUID().toString().substring(0, 6)).andExpect(status().isCreated())).get("id").asString();
        call(post("/api/v1/admin/payments/manual/" + transferId + "/verify"), financeA, Map.of("amount", "700.00")).andExpect(status().isOk());

        JsonNode after = data(call(get(url), financeA, null)).get("todayTotals");
        assertThat(after.get("cashOnDelivery").decimalValue().subtract(before.get("cashOnDelivery").decimalValue())).isEqualByComparingTo("1500.00");
        assertThat(after.get("online").decimalValue().subtract(before.get("online").decimalValue())).isEqualByComparingTo("700.00");
        assertThat(after.get("total").decimalValue().subtract(before.get("total").decimalValue())).isEqualByComparingTo("2200.00");
        call(get(url).param("from", "2026-01-01").param("to", "2026-12-31"), financeA, null).andExpect(status().isBadRequest());
    }

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13, 'I', 'H', 'D', 'R'};
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 16, 'J', 'F', 'I', 'F', 0, 1, 1};

    private static org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder upload(String url, String name, byte[] image) {
        var builder = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(url);
        builder.file(new org.springframework.mock.web.MockMultipartFile("image", "qr.png", "image/png", image));
        builder.param("name", name);
        return builder;
    }

    // ---- helpers ----------------------------------------------------------------------------------------------

    private UUID order(String method, String total) {
        UUID id = UUID.randomUUID();
        BigDecimal t = new BigDecimal(total);
        Instant due = method.equals("CASH_ON_DELIVERY") ? null : Instant.now().plusSeconds(86_400);
        terms.put(id, new OrderClient.PaymentTerms(id, "HB-" + id.toString().substring(0, 8), customer, "PLACED", method, t,
                BigDecimal.ZERO, BigDecimal.ZERO, t, due));
        return id;
    }

    private static OrderClient.PaymentTerms withStatus(OrderClient.PaymentTerms t, String status) {
        return new OrderClient.PaymentTerms(t.orderId(), t.orderNumber(), t.customerId(), status, t.paymentMethod(), t.totalPayable(),
                t.verifiedPaid(), t.refunded(), t.balanceDue(), t.paymentDueAt());
    }

    private Map<String, Object> body(UUID order, String method, String amount, String reference) {
        Map<String, Object> body = new HashMap<>();
        body.put("orderId", order);
        body.put("method", method);
        body.put("amount", amount);
        body.put("reference", reference);
        body.put("paidAt", Instant.now().minusSeconds(600).toString());
        return body;
    }

    private ResultActions report(String token, String key, UUID order, String method, String amount, String reference) throws Exception {
        return call(post("/api/v1/payments/manual").header("Idempotency-Key", key), token, body(order, method, amount, reference));
    }

    private BigDecimal balance(UUID order) {
        return jdbc.sql("select verified_paid from order_balances where order_id = :o").param("o", order).query(BigDecimal.class).optional().orElse(null);
    }

    private long balanceEvents(UUID order) {
        return jdbc.sql("select count(*) from outbox_events where event_type = 'payment.balance-changed' and aggregate_id = :o")
                .param("o", order.toString()).query(Long.class).single();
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
