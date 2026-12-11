package com.multivendor.marketplace.device;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.security.Role;
import com.multivendor.marketplace.device.client.AuthSessionsClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(DeviceTestSupport.class)
class DeviceFlowIntegrationTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    com.multivendor.marketplace.shared.test.TestTenant testTenant;
    @Autowired
    JsonMapper json;
    @Autowired
    JdbcClient jdbc;
    @MockitoBean
    AuthSessionsClient auth;

    UUID user;
    String token;

    @BeforeEach
    void newUser() {
        user = UUID.randomUUID();
        token = DeviceTestSupport.userToken(user, Role.CUSTOMER);
    }

    @Test
    void aNewMarketplaceIsSetUpWhenTenantServiceAnnouncesIt() throws Exception {
        com.multivendor.marketplace.shared.test.TenantProvisioningCheck.newMarketplaceIsSetUp(mvc, jdbc,
                DeviceTestSupport.serviceToken("tenant-service", "internal events.deliver"), "devices");
    }

    @Test
    void signInsBuildTheDeviceListAndHistory() throws Exception {
        Instant t0 = Instant.now().minusSeconds(3600);
        signedIn("phone-0001-abcd", "Sita's Pixel 8", "android", "1.4.2", "203.0.113.5", t0);
        signedIn("laptop-0001-abcd", null, "web", null, "198.51.100.7", t0.plusSeconds(600));
        String repeated = event("auth.signed-in", t0.plusSeconds(1200), activity("phone-0001-abcd", "Sita's Pixel 8", "android", "1.5.0", "203.0.113.9"));
        deliver(repeated).andExpect(jsonPath("$.message").value("Event processed."));
        deliver(repeated).andExpect(jsonPath("$.message").value("Event already processed."));
        // A late event never rolls the device back.
        signedIn("phone-0001-abcd", null, "android", "1.0.0", "192.0.2.1", t0.minusSeconds(600));
        // A failed attempt is history, never a device.
        deliver(event("auth.sign-in-failed", t0.plusSeconds(1300), with(activity("stranger-0001-x", null, "web", null, "192.0.2.66"),
                "reason", "INVALID_CREDENTIALS")));

        JsonNode devices = data(mvc.perform(get("/api/v1/devices").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header("X-Device-Id", "phone-0001-abcd")).andExpect(status().isOk()));
        assertThat(devices).hasSize(2);
        JsonNode phone = devices.get(0);
        assertThat(phone.get("name").asString()).isEqualTo("Sita's Pixel 8");
        assertThat(phone.get("appVersion").asString()).isEqualTo("1.5.0");
        assertThat(phone.get("lastIp").asString()).isEqualTo("203.0.113.9");
        assertThat(phone.get("current").asBoolean()).isTrue();
        assertThat(phone.get("signedIn").asBoolean()).isTrue();
        assertThat(phone.has("deviceId")).isFalse();
        assertThat(devices.get(1).get("current").asBoolean()).isFalse();

        JsonNode page = data(mvc.perform(get("/api/v1/devices/login-history").param("size", "2")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)).andExpect(status().isOk()));
        assertThat(page.get("content")).hasSize(2);
        assertThat(page.get("content").get(0).get("eventType").asString()).isEqualTo("SIGN_IN_FAILED");
        JsonNode rest = data(mvc.perform(get("/api/v1/devices/login-history").param("cursor", page.get("nextCursor").asString())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)).andExpect(status().isOk()));
        assertThat(rest.get("content")).hasSize(3);
        assertThat(rest.get("hasMore").asBoolean()).isFalse();

        // Another user sees none of it.
        String other = DeviceTestSupport.userToken(UUID.randomUUID(), Role.CUSTOMER);
        assertThat(data(mvc.perform(get("/api/v1/devices").header(HttpHeaders.AUTHORIZATION, "Bearer " + other)))).isEmpty();
        assertThat(data(mvc.perform(get("/api/v1/devices/login-history").header(HttpHeaders.AUTHORIZATION, "Bearer " + other)))
                .get("content")).isEmpty();
    }

    @Test
    void signingOutADeviceEndsItsSessionsAndNotifications() throws Exception {
        signedIn("phone-0002-abcd", "Phone", "ios", "2.0.0", "203.0.113.5", Instant.now().minusSeconds(60));
        UUID id = UUID.fromString(data(mvc.perform(get("/api/v1/devices").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)))
                .get(0).get("id").asString());
        mvc.perform(put("/api/v1/devices/" + id + "/push-token").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"fcm-token-0123456789abcdefghij\"}").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.pushEnabled").value(true));

        // Someone else's device is simply not found, and auth-service is never asked.
        String other = DeviceTestSupport.userToken(UUID.randomUUID(), Role.CUSTOMER);
        mvc.perform(post("/api/v1/devices/" + id + "/sign-out").header(HttpHeaders.AUTHORIZATION, "Bearer " + other))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("DEVICE_NOT_FOUND"));
        verify(auth, never()).signOutDevice(any(), any());

        when(auth.signOutDevice(user, "phone-0002-abcd")).thenReturn(ApiResponse.ok(Map.of("sessionsEnded", 2), "Device signed out."));
        mvc.perform(post("/api/v1/devices/" + id + "/sign-out").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Device signed out."))
                .andExpect(jsonPath("$.data.signedIn").value(false))
                .andExpect(jsonPath("$.data.pushEnabled").value(false));
        verify(auth).signOutDevice(eq(user), eq("phone-0002-abcd"));

        // A signed-out device cannot register for notifications until it signs in again.
        mvc.perform(put("/api/v1/devices/" + id + "/push-token").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"fcm-token-0123456789abcdefghij\"}").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        signedIn("phone-0002-abcd", null, "ios", null, "203.0.113.5", Instant.now());
        mvc.perform(get("/api/v1/devices").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(jsonPath("$.data[0].signedIn").value(true));
        mvc.perform(delete("/api/v1/devices/" + id + "/push-token").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.pushEnabled").value(false));
    }

    @Test
    void notificationServiceFindsAUsersPushTokensAndForgetsRejectedOnes() throws Exception {
        signedIn("tablet-0003-abcd", "Tablet", "android", "2.0.0", "203.0.113.5", Instant.now().minusSeconds(30));
        UUID id = UUID.fromString(data(mvc.perform(get("/api/v1/devices").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)))
                .get(0).get("id").asString());
        // Open on every plan: notifications do not need device management.
        testTenant.without(com.multivendor.marketplace.shared.kernel.tenant.Feature.DEVICE_MANAGEMENT);
        mvc.perform(put("/api/v1/devices/" + id + "/push-token").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"fcm-token-tablet-0123456789\"}").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk());

        // Apps name themselves by X-Device-Id, without needing the device list (which is a plan feature).
        mvc.perform(put("/api/v1/devices/current/push-token").header("X-Device-Id", "tablet-0003-abcd").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"fcm-token-tablet-0123456789\"}").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.current").value(true)).andExpect(jsonPath("$.data.pushEnabled").value(true));
        mvc.perform(put("/api/v1/devices/current/push-token").header("X-Device-Id", "never-signed-in-01").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"fcm-token-tablet-0123456789\"}").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("DEVICE_NOT_FOUND"));

        String notifications = DeviceTestSupport.serviceToken("communication-service", "internal devices.push-tokens");
        mvc.perform(get("/internal/v1/devices/push-tokens").param("userId", user.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + notifications))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].token").value("fcm-token-tablet-0123456789"))
                .andExpect(jsonPath("$.data[0].platform").value("android"));
        // Users and other services cannot read tokens.
        mvc.perform(get("/internal/v1/devices/push-tokens").param("userId", user.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isForbidden());
        mvc.perform(get("/internal/v1/devices/push-tokens").param("userId", user.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + DeviceTestSupport.serviceToken("order-service", "internal")))
                .andExpect(status().isForbidden());

        for (int i = 0; i < 2; i++) {   // idempotent
            mvc.perform(post("/internal/v1/devices/push-tokens/forget").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"token\":\"fcm-token-tablet-0123456789\"}")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + notifications))
                    .andExpect(status().isOk());
        }
        mvc.perform(get("/internal/v1/devices/push-tokens").param("userId", user.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + notifications))
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void deviceManagementIsAPlanFeature() throws Exception {
        testTenant.without(com.multivendor.marketplace.shared.kernel.tenant.Feature.DEVICE_MANAGEMENT);
        mvc.perform(get("/api/v1/devices").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FEATURE_NOT_IN_PLAN"));
    }

    @Test
    void superAdminSignInsAreRecordedAtThePlatformLevel() throws Exception {
        Map<String, Object> envelope = new HashMap<>(json.readValue(event("auth.signed-in", Instant.now(),
                activity("console-0001-abcd", "Console", "web", null, "198.51.100.9")), Map.class));
        envelope.put("tenant", "platform");
        deliver(json.writeValueAsString(envelope)).andExpect(status().is2xxSuccessful());
        long recorded = com.multivendor.marketplace.shared.kernel.tenant.TenantContext.call("platform", () ->
                jdbc.sql("select count(*) from devices where user_id = :u").param("u", user).query(Long.class).single());
        assertThat(recorded).isEqualTo(1);
        // Not in the marketplace.
        assertThat(jdbc.sql("select count(*) from devices where user_id = :u").param("u", user).query(Long.class).single()).isZero();
    }

    @Test
    void onlyAuthServiceMayReportSignIns() throws Exception {
        String forged = event("auth.signed-in", Instant.now(), activity("evil-0001-abcd", "Evil", "web", null, "192.0.2.1"));
        mvc.perform(post("/internal/v1/events").contentType(MediaType.APPLICATION_JSON).content(forged)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + DeviceTestSupport.serviceToken("catalog-service", "internal events.deliver")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(post("/internal/v1/events").contentType(MediaType.APPLICATION_JSON)
                        .content(forged.replace("\"auth-service\"", "\"catalog-service\""))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + DeviceTestSupport.serviceToken("catalog-service", "internal events.deliver")))
                .andExpect(status().isForbidden());
        mvc.perform(post("/internal/v1/events").contentType(MediaType.APPLICATION_JSON).content(forged)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isForbidden());
        assertThat(jdbc.sql("select count(*) from devices where user_id = :u").param("u", user).query(Long.class).single()).isZero();
    }

    @Test
    void adminsInvestigateAndHistoryCannotBeAltered() throws Exception {
        signedIn("tablet-0001-abcd", "Tablet", "android", null, "198.51.100.200", Instant.now());
        mvc.perform(get("/api/v1/admin/devices/login-events").param("ip", "198.51.100.200")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isForbidden());
        String admin = DeviceTestSupport.userToken(UUID.randomUUID(), Role.ADMIN);
        mvc.perform(get("/api/v1/admin/devices/login-events").param("ip", "198.51.100.200").param("type", "SIGNED_IN")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.content[0].userId").value(user.toString()));
        mvc.perform(get("/api/v1/admin/devices/users/" + user).header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].deviceId").value("tablet-0001-abcd"));
        mvc.perform(get("/api/v1/admin/devices/login-events").param("type", "DROP TABLE").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        assertThatThrownBy(() -> jdbc.sql("delete from login_events").update()).hasMessageContaining("append-only");
    }

    // ---- helpers ------------------------------------------------------------------------------------

    @Test
    void aClosedAccountLosesItsDevicesAndPushTokensButKeepsItsSignInHistory() throws Exception {
        signedIn("phone-0009-abcd", "Hari's phone", "android", "1.5.0", "203.0.113.20", Instant.now().minusSeconds(60));
        deliver(event("auth.account-deleted", Instant.now(), Map.of("userId", user, "deletedAt", Instant.now().toString())))
                .andExpect(status().isOk());
        assertThat(jdbc.sql("select count(*) from devices where user_id = :u").param("u", user).query(Long.class).single()).isZero();
        assertThat(jdbc.sql("select count(*) from login_events where user_id = :u")
                .param("u", user).query(Long.class).single()).isEqualTo(1);
    }

    private void signedIn(String deviceId, String name, String platform, String appVersion, String ip, Instant at) throws Exception {
        deliver(event("auth.signed-in", at, activity(deviceId, name, platform, appVersion, ip))).andExpect(status().isOk());
    }

    private Map<String, Object> activity(String deviceId, String name, String platform, String appVersion, String ip) {
        Map<String, Object> a = new HashMap<>();
        a.put("userId", user);
        a.put("sessionId", UUID.randomUUID());
        a.put("method", "PASSWORD");
        a.put("deviceId", deviceId);
        a.put("deviceName", name);
        a.put("platform", platform);
        a.put("appVersion", appVersion);
        a.put("ipAddress", ip);
        a.put("userAgent", "HimalBazaar/test");
        return a;
    }

    private static Map<String, Object> with(Map<String, Object> map, String key, Object value) {
        map.put(key, value);
        return map;
    }

    private String event(String type, Instant at, Map<String, Object> payload) {
        return json.writeValueAsString(Map.of("id", UUID.randomUUID(), "type", type, "aggregateId", user, "source", "auth-service",
                "occurredAt", at.toString(), "payload", payload));
    }

    private ResultActions deliver(String event) throws Exception {
        return mvc.perform(post("/internal/v1/events").contentType(MediaType.APPLICATION_JSON).content(event)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + DeviceTestSupport.serviceToken("auth-service", "internal events.deliver")));
    }

    private JsonNode data(ResultActions actions) throws Exception {
        return json.readTree(actions.andReturn().getResponse().getContentAsString()).get("data");
    }
}
