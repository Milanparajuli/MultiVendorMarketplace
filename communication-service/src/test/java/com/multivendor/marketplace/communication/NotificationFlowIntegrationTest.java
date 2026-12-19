package com.multivendor.marketplace.communication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.multivendor.marketplace.communication.channel.DeliveryException;
import com.multivendor.marketplace.communication.channel.EmailMessage;
import com.multivendor.marketplace.communication.channel.MailGateway;
import com.multivendor.marketplace.communication.channel.PushGateway;
import com.multivendor.marketplace.communication.client.AuthUsersClient;
import com.multivendor.marketplace.communication.client.DevicePushClient;
import com.multivendor.marketplace.communication.client.VendorMembersClient;
import com.multivendor.marketplace.communication.dispatch.Dispatcher;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.security.Role;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

/** Events become notifications for the right people, by email, push and in the app; failures are retried. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(CommunicationTestSupport.class)
class NotificationFlowIntegrationTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    JsonMapper json;
    @Autowired
    Dispatcher dispatcher;
    @MockitoBean
    MailGateway mail;
    @MockitoBean
    PushGateway push;
    @MockitoBean
    AuthUsersClient users;
    @MockitoBean
    VendorMembersClient vendors;
    @MockitoBean
    DevicePushClient devices;

    UUID customer = UUID.randomUUID();
    UUID owner = UUID.randomUUID();
    UUID staff = UUID.randomUUID();
    UUID vendor = UUID.randomUUID();

    @BeforeEach
    void people() {
        jdbc.sql("delete from notification_requests").update();   // each test counts only its own
        jdbc.sql("delete from work_items").update();
        reset(mail, push, users, vendors, devices);
        when(push.enabled()).thenReturn(true);
        when(push.send(anyString(), anyString(), anyString(), anyMap())).thenReturn(PushGateway.PushResult.SENT);
        for (UUID u : List.of(customer, owner, staff)) {
            when(users.get(u)).thenReturn(ApiResponse.ok(new AuthUsersClient.UserContact(u, u + "@shop.test", "Person", "ACTIVE"), "ok"));
            when(devices.forUser(u)).thenReturn(ApiResponse.ok(List.of(), "ok"));
        }
        when(devices.forUser(customer)).thenReturn(ApiResponse.ok(List.of(
                new DevicePushClient.PushTarget(UUID.randomUUID(), "android", "token-good"),
                new DevicePushClient.PushTarget(UUID.randomUUID(), "ios", "token-gone")), "ok"));
        when(push.send(eq("token-gone"), anyString(), anyString(), anyMap())).thenReturn(PushGateway.PushResult.TOKEN_REJECTED);
        when(vendors.members(vendor, "MANAGE_ORDERS")).thenReturn(ApiResponse.ok(List.of(
                new VendorMembersClient.Member(vendor, owner), new VendorMembersClient.Member(vendor, staff)), "ok"));
    }

    @org.junit.jupiter.api.BeforeEach
    void mailServer() {
        CommunicationTestSupport.mailServer(jdbc);
    }

    @Test
    void storesHearOfAPrepaidOrderOnlyOnceItIsPaid() throws Exception {
        List<Map<String, Object>> parts = List.of(Map.of("vendorOrderId", UUID.randomUUID(), "vendorId", vendor, "vendorName", "Everest Tea"));
        long before = count("select count(*) from notifications");
        deliver(event("order.placed", "order-service", Map.of("orderId", UUID.randomUUID(), "orderNumber", "HB-1002",
                "customerId", customer, "totalPayable", "100.00", "paymentMethod", "ESEWA", "vendorOrders", parts)), "order-service")
                .andExpect(status().isOk());
        drain();
        assertThat(count("select count(*) from notifications")).isEqualTo(before + 1);   // the customer only
        deliver(event("order.ready-for-stores", "order-service", Map.of("orderNumber", "HB-1002", "vendorOrders", parts)), "order-service")
                .andExpect(status().isOk());
        drain();
        assertThat(count("select count(*) from notifications")).isEqualTo(before + 3);   // and now the two of the store
    }

    @Test
    void aPlacedOrderTellsTheCustomerAndTheStoreTeam() throws Exception {
        UUID orderId = UUID.randomUUID();
        String event = event("order.placed", "order-service", Map.of("orderId", orderId, "orderNumber", "HB-1001", "customerId", customer,
                "totalPayable", "2650.00", "paymentMethod", "CASH_ON_DELIVERY", "placedAt", Instant.now().toString(),
                "vendorOrders", List.of(Map.of("vendorOrderId", UUID.randomUUID(), "vendorId", vendor, "vendorName", "Everest Tea"))));
        deliver(event, "order-service").andExpect(status().isOk());
        deliver(event, "order-service").andExpect(status().isOk());   // redelivered: no duplicates
        drain();

        assertThat(count("select count(*) from notifications")).isEqualTo(3);
        ArgumentCaptor<EmailMessage> emails = ArgumentCaptor.forClass(EmailMessage.class);
        verify(mail, times(3)).send(emails.capture());
        EmailMessage toCustomer = emails.getAllValues().stream().filter(m -> m.to().startsWith(customer.toString())).findFirst().orElseThrow();
        assertThat(toCustomer.subject()).isEqualTo("Order HB-1001 placed");
        assertThat(toCustomer.html()).contains("https://test-01938000.shop.test/account/orders/" + orderId);
        // Push: sent to the good token; the rejected one is forgotten in device-service.
        verify(push).send(eq("token-good"), eq("Order HB-1001 placed"), anyString(), anyMap());
        verify(devices).forget(new DevicePushClient.ForgetRequest("token-gone"));
        assertThat(count("select count(*) from deliveries where status = 'SENT'")).isEqualTo(4);   // 3 emails + customer's push
        assertThat(count("select count(*) from deliveries where status = 'SKIPPED'")).isEqualTo(2); // store team has no devices

        // The customer's bell.
        String me = CommunicationTestSupport.userToken(customer, Role.CUSTOMER);
        mvc.perform(get("/api/v1/notifications/unread-count").header(HttpHeaders.AUTHORIZATION, "Bearer " + me))
                .andExpect(jsonPath("$.data.unread").value(1));
        String id = json.readTree(mvc.perform(get("/api/v1/notifications").header(HttpHeaders.AUTHORIZATION, "Bearer " + me))
                        .andExpect(jsonPath("$.data.content.length()").value(1))
                        .andExpect(jsonPath("$.data.content[0].kind").value("ORDER_PLACED"))
                        .andExpect(jsonPath("$.data.content[0].link").value("/account/orders/" + orderId))
                        .andReturn().getResponse().getContentAsString())
                .get("data").get("content").get(0).get("id").asString();
        // Someone else cannot read or mark it.
        mvc.perform(post("/api/v1/notifications/" + id + "/read")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + CommunicationTestSupport.userToken(owner, Role.VENDOR_OWNER)))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOTIFICATION_NOT_FOUND"));
        mvc.perform(post("/api/v1/notifications/" + id + "/read").header(HttpHeaders.AUTHORIZATION, "Bearer " + me))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/notifications").param("unreadOnly", "true").header(HttpHeaders.AUTHORIZATION, "Bearer " + me))
                .andExpect(jsonPath("$.data.content.length()").value(0));
        mvc.perform(get("/api/v1/notifications")).andExpect(status().isUnauthorized());
    }

    @Test
    void nobodyIsToldAboutTheirOwnActionAndReasonsAreEscapedInEmails() throws Exception {
        Map<String, Object> part = Map.of("orderId", UUID.randomUUID(), "orderNumber", "HB-1002", "customerId", customer,
                "vendorOrderId", UUID.randomUUID(), "vendorId", vendor, "vendorName", "Everest Tea", "status", "CANCELLED",
                "by", "CUSTOMER", "reason", "Changed my mind");
        deliver(event("order.vendor-order-status-changed", "order-service", part), "order-service").andExpect(status().isOk());
        drain();
        // The customer cancelled: only the store hears of it.
        assertThat(count("select count(*) from notifications where user_id = '" + customer + "'")).isZero();
        assertThat(count("select count(*) from notifications where kind = 'STORE_ORDER_CANCELLED'")).isEqualTo(2);

        reset(mail);
        Map<String, Object> rejected = new java.util.HashMap<>(part);
        rejected.put("status", "REJECTED");
        rejected.put("by", "VENDOR");
        rejected.put("reason", "<script>alert(1)</script> out of stock");
        deliver(event("order.vendor-order-status-changed", "order-service", rejected), "order-service").andExpect(status().isOk());
        drain();
        ArgumentCaptor<EmailMessage> email = ArgumentCaptor.forClass(EmailMessage.class);
        verify(mail).send(email.capture());   // the customer only: the store rejected it itself
        assertThat(email.getValue().html()).doesNotContain("<script>").contains("&lt;script&gt;");
    }

    @Test
    void backInStockQuestionsAndCartRemindersReachTheRightPeople() throws Exception {
        UUID other = UUID.randomUUID();
        when(users.get(other)).thenReturn(ApiResponse.ok(new AuthUsersClient.UserContact(other, other + "@shop.test", "Person", "ACTIVE"), "ok"));
        when(devices.forUser(other)).thenReturn(ApiResponse.ok(List.of(), "ok"));
        when(vendors.members(vendor, "REPLY_REVIEWS")).thenReturn(ApiResponse.ok(List.of(new VendorMembersClient.Member(vendor, owner)), "ok"));
        UUID product = UUID.randomUUID();
        deliver(event("catalog.back-in-stock", "catalog-service", Map.of("productId", product, "slug", "goldstar-shoe", "title", "Goldstar shoe",
                "variant", "Size 42", "variantId", UUID.randomUUID(), "customerIds", List.of(customer, other))), "catalog-service").andExpect(status().isOk());
        deliver(event("catalog.question-asked", "catalog-service", Map.of("questionId", UUID.randomUUID(), "productId", product, "vendorId", vendor,
                "slug", "goldstar-shoe", "title", "Goldstar shoe", "question", "Is it true to size?")), "catalog-service").andExpect(status().isOk());
        deliver(event("catalog.question-answered", "catalog-service", Map.of("questionId", UUID.randomUUID(), "productId", product,
                "customerId", customer, "slug", "goldstar-shoe", "title", "Goldstar shoe")), "catalog-service").andExpect(status().isOk());
        deliver(event("order.cart-abandoned", "order-service", Map.of("customerId", customer, "items", 2, "subtotal", "4000",
                "cartChangedAt", Instant.now().toString())), "order-service").andExpect(status().isOk());
        drain();

        assertThat(count("select count(*) from notifications where kind = 'BACK_IN_STOCK'")).isEqualTo(2);
        assertThat(count("select count(*) from notifications where kind = 'QUESTION_ASKED' and user_id = '" + owner + "'")).isEqualTo(1);
        assertThat(jdbc.sql("select link from notifications where kind = 'QUESTION_ANSWERED'").query(String.class).single())
                .isEqualTo("/products/goldstar-shoe#questions");
        assertThat(jdbc.sql("select body from notifications where kind = 'CART_REMINDER'").query(String.class).single())
                .contains("2 items are waiting in your cart (Rs 4000.00)");
        ArgumentCaptor<EmailMessage> emails = ArgumentCaptor.forClass(EmailMessage.class);
        verify(mail, times(3)).send(emails.capture());   // back in stock (2) and the cart; questions are in the app only
        assertThat(emails.getAllValues()).anyMatch(m -> m.subject().equals("Back in stock: Goldstar shoe"));
    }

    @Test
    void aFailedEmailIsRetriedAndOnlyThatChannel() throws Exception {
        doThrow(new DeliveryException("SMTP down")).when(mail).send(any());
        deliver(event("auth.password-changed", "auth-service", Map.of("userId", customer, "how", "RESET")), "auth-service")
                .andExpect(status().isOk());
        drain();
        assertThat(count("select count(*) from deliveries where channel = 'EMAIL' and status = 'PENDING'")).isEqualTo(1);
        assertThat(count("select count(*) from work_items where task = 'SEND' and attempts = 1")).isEqualTo(1);

        reset(mail);
        jdbc.sql("update work_items set next_attempt_at = now()").update();
        drain();
        verify(mail).send(any());
        assertThat(count("select count(*) from deliveries where channel = 'EMAIL' and status = 'SENT'")).isEqualTo(1);
        assertThat(count("select count(*) from work_items")).isZero();
    }

    @Test
    void onlyTheServiceThatOwnsAnEventMaySendIt() throws Exception {
        String forged = event("order.placed", "vendor-service", Map.of("orderId", UUID.randomUUID(), "orderNumber", "HB-1",
                "customerId", customer, "totalPayable", "1.00"));
        deliver(forged, "vendor-service").andExpect(status().isForbidden());
        assertThat(count("select count(*) from notification_requests")).isZero();
    }

    @Test
    void aStoreApplicationReachesTheMarketplaceReviewersNotTheApplicant() throws Exception {
        UUID admin = UUID.randomUUID();
        UUID moderator = UUID.randomUUID();
        for (UUID u : List.of(admin, moderator)) {
            when(users.get(u)).thenReturn(ApiResponse.ok(new AuthUsersClient.UserContact(u, u + "@shop.test", "Staff", "ACTIVE"), "ok"));
            when(devices.forUser(u)).thenReturn(ApiResponse.ok(List.of(), "ok"));
        }
        when(users.withRole("ADMIN")).thenReturn(ApiResponse.ok(List.of(admin), "ok"));
        when(users.withRole("MODERATOR")).thenReturn(ApiResponse.ok(List.of(moderator), "ok"));
        Map<String, Object> applied = new java.util.HashMap<>(Map.of("vendorId", vendor, "ownerUserId", owner,
                "displayName", "Everest Tea", "to", "PENDING_REVIEW"));
        applied.put("from", null);
        deliver(event("vendor.status-changed", "vendor-service", applied), "vendor-service").andExpect(status().isOk());
        drain();

        assertThat(kinds(admin)).containsExactly("STORE_APPLICATION_RECEIVED");
        assertThat(kinds(moderator)).containsExactly("STORE_APPLICATION_RECEIVED");
        assertThat(kinds(owner)).isEmpty();
        assertThat(jdbc.sql("select title || '|' || link from notifications where user_id = :u").param("u", admin).query(String.class).single())
                .isEqualTo("New store application: Everest Tea|/admin/stores/" + vendor);

        // Resubmitted after the reviewers asked for more: a different event, worded as such.
        deliver(event("vendor.status-changed", "vendor-service", Map.of("vendorId", vendor, "ownerUserId", owner,
                "displayName", "Everest Tea", "from", "NEEDS_INFO", "to", "PENDING_REVIEW")), "vendor-service").andExpect(status().isOk());
        drain();
        assertThat(jdbc.sql("select title from notifications where user_id = :u order by created_at desc limit 1").param("u", admin)
                .query(String.class).single()).isEqualTo("Application resubmitted: Everest Tea");
    }

    @Test
    void refundsReturnsPayoutsAndOverduePaymentsReachTheRightPeople() throws Exception {
        UUID finance = UUID.randomUUID();
        when(users.get(finance)).thenReturn(ApiResponse.ok(new AuthUsersClient.UserContact(finance, "fin@shop.test", "Fin", "ACTIVE"), "ok"));
        when(devices.forUser(finance)).thenReturn(ApiResponse.ok(List.of(), "ok"));
        when(users.withRole("FINANCE")).thenReturn(ApiResponse.ok(List.of(finance), "ok"));
        when(vendors.members(vendor, "VIEW_FINANCE")).thenReturn(ApiResponse.ok(List.of(new VendorMembersClient.Member(vendor, owner)), "ok"));
        UUID orderId = UUID.randomUUID();
        deliver(event("order.return-decided", "order-service", Map.of("returnId", UUID.randomUUID(), "orderId", orderId,
                "orderNumber", "2083/84-000007", "customerId", customer, "vendorId", vendor, "vendorName", "Everest Tea", "status", "APPROVED")),
                "order-service").andExpect(status().isOk());
        deliver(event("payment.refunded", "payment-service", Map.of("id", UUID.randomUUID(), "orderId", orderId, "orderNumber", "2083/84-000007",
                "customerId", customer, "channel", "ESEWA", "amount", "450.00")), "payment-service").andExpect(status().isOk());
        deliver(event("payment.verification-overdue", "payment-service", Map.of("paymentId", UUID.randomUUID(), "orderId", orderId,
                "orderNumber", "2083/84-000007", "method", "BANK_TRANSFER", "amount", "1200.00")), "payment-service").andExpect(status().isOk());
        UUID statement = UUID.randomUUID();
        deliver(event("finance.payout-recorded", "finance-service", Map.of("payoutId", UUID.randomUUID(), "statementId", statement,
                "vendorId", vendor, "gross", "1000.00", "tds", "10.00", "net", "990.00", "method", "BANK_TRANSFER", "reference", "TX-9")),
                "finance-service").andExpect(status().isOk());
        drain();

        assertThat(kinds(customer)).containsExactlyInAnyOrder("RETURN_APPROVED", "REFUND_SENT");
        assertThat(kinds(finance)).containsExactly("PAYMENT_AWAITING_CHECK");
        assertThat(kinds(owner)).containsExactly("PAYOUT_SENT");
        assertThat(jdbc.sql("select link from notifications where user_id = :u").param("u", owner).query(String.class).single())
                .isEqualTo("/seller/" + vendor + "/earnings/statements/" + statement);
        assertThat(jdbc.sql("select body from notifications where user_id = :u").param("u", owner).query(String.class).single())
                .contains("990.00").contains("TDS Rs 10.00");
    }

    @Test
    void campaignsReachTheirAudienceWhenTheAppAsks() throws Exception {
        String admin = CommunicationTestSupport.userToken(UUID.randomUUID(), Role.ADMIN);
        Map<String, Object> offer = Map.of("title", "Dashain sale", "body", "Up to 40% off phones.", "link", "/products?q=phone",
                "couponCode", "dashain40", "audience", "CUSTOMERS", "showOnStorefront", true, "endsAt", Instant.now().plusSeconds(86_400).toString());
        mvc.perform(post("/api/v1/admin/campaigns").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(offer))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + CommunicationTestSupport.userToken(owner, Role.VENDOR_OWNER)))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/admin/campaigns").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("title", "x", "body", "y", "audience", "CUSTOMERS",
                                "endsAt", Instant.now().plusSeconds(100L * 86_400).toString())))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(jsonPath("$.code").value("CAMPAIGN_DATES_INVALID"));
        String id = json.readTree(mvc.perform(post("/api/v1/admin/campaigns").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(offer)).header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("data").get("id").asString();

        String me = CommunicationTestSupport.userToken(customer, Role.CUSTOMER);
        mvc.perform(get("/api/v1/notifications/unread-count").header(HttpHeaders.AUTHORIZATION, "Bearer " + me))
                .andExpect(jsonPath("$.data.unread").value(1));
        mvc.perform(get("/api/v1/notifications/unread-count").header(HttpHeaders.AUTHORIZATION, "Bearer " + me))
                .andExpect(jsonPath("$.data.unread").value(1));   // asked again: still once
        mvc.perform(get("/api/v1/notifications").header(HttpHeaders.AUTHORIZATION, "Bearer " + me))
                .andExpect(jsonPath("$.data.content[0].kind").value("CAMPAIGN"))
                .andExpect(jsonPath("$.data.content[0].body").value("Up to 40% off phones. Use code DASHAIN40."))
                .andExpect(jsonPath("$.data.content[0].link").value("/products?q=phone"));
        // A store team is not a customer audience.
        mvc.perform(get("/api/v1/notifications/unread-count")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + CommunicationTestSupport.userToken(owner, Role.VENDOR_OWNER)))
                .andExpect(jsonPath("$.data.unread").value(0));
        mvc.perform(get("/api/v1/campaigns/offers")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.id == '" + id + "')].couponCode").value("DASHAIN40"));
        mvc.perform(get("/api/v1/admin/campaigns").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(jsonPath("$.data.content[?(@.id == '" + id + "')].reached").value(1))
                .andExpect(jsonPath("$.data.content[?(@.id == '" + id + "')].status").value("LIVE"));
        mvc.perform(post("/api/v1/admin/campaigns/" + id + "/end").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/campaigns/offers")).andExpect(jsonPath("$.data[?(@.id == '" + id + "')]").isEmpty());
    }

    private List<String> kinds(UUID user) {
        return jdbc.sql("select kind from notifications where user_id = :u").param("u", user).query(String.class).list();
    }

    private void drain() {
        while (dispatcher.runOnce() > 0) {
            // until nothing is due
        }
    }

    private long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }

    private String event(String type, String source, Map<String, Object> payload) {
        return json.writeValueAsString(Map.of("id", UUID.randomUUID(), "type", type, "aggregateId", UUID.randomUUID().toString(),
                "source", source, "occurredAt", Instant.now().toString(), "payload", payload));
    }

    private ResultActions deliver(String event, String source) throws Exception {
        return mvc.perform(post("/internal/v1/events").contentType(MediaType.APPLICATION_JSON).content(event)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + CommunicationTestSupport.serviceToken(source, "internal events.deliver")));
    }
}
