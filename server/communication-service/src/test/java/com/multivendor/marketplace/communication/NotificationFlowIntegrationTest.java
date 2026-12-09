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
        jdbc.sql("delete from public.work_items").update();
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

    @Test
    void aPlacedOrderTellsTheCustomerAndTheStoreTeam() throws Exception {
        UUID orderId = UUID.randomUUID();
        String event = event("order.placed", "order-service", Map.of("orderId", orderId, "orderNumber", "HB-1001", "customerId", customer,
                "totalPayable", "2650.00", "paymentMethod", "ESEWA", "placedAt", Instant.now().toString(),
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
    void aFailedEmailIsRetriedAndOnlyThatChannel() throws Exception {
        doThrow(new DeliveryException("SMTP down")).when(mail).send(any());
        deliver(event("auth.password-changed", "auth-service", Map.of("userId", customer, "how", "RESET")), "auth-service")
                .andExpect(status().isOk());
        drain();
        assertThat(count("select count(*) from deliveries where channel = 'EMAIL' and status = 'PENDING'")).isEqualTo(1);
        assertThat(count("select count(*) from public.work_items where task = 'SEND' and attempts = 1")).isEqualTo(1);

        reset(mail);
        jdbc.sql("update public.work_items set next_attempt_at = now()").update();
        drain();
        verify(mail).send(any());
        assertThat(count("select count(*) from deliveries where channel = 'EMAIL' and status = 'SENT'")).isEqualTo(1);
        assertThat(count("select count(*) from public.work_items")).isZero();
    }

    @Test
    void onlyTheServiceThatOwnsAnEventMaySendIt() throws Exception {
        String forged = event("order.placed", "vendor-service", Map.of("orderId", UUID.randomUUID(), "orderNumber", "HB-1",
                "customerId", customer, "totalPayable", "1.00"));
        deliver(forged, "vendor-service").andExpect(status().isForbidden());
        assertThat(count("select count(*) from notification_requests")).isZero();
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
