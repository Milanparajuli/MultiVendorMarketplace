package com.multivendor.marketplace.tenant;

import com.multivendor.marketplace.shared.kernel.security.Role;
import com.multivendor.marketplace.tenant.tenant.TenantAdminService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TenantTestSupport.class)
class TenantFlowIntegrationTest {

    static final List<String> SERVICES = List.of("auth-service", "vendor-service", "catalog-service", "inventory-service",
            "device-service", "order-service", "payment-service", "communication-service", "transfer-service", "finance-service", "accounting-service");

    @Autowired
    MockMvc mvc;
    @Autowired
    JsonMapper json;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    TenantAdminService admin;

    final String superAdmin = TenantTestSupport.userToken(UUID.randomUUID(), Role.SUPER_ADMIN);

    @Test
    void superAdminCreatesAMarketplaceThatOpensWhenEveryServiceIsReady() throws Exception {
        String slug = "himal-" + suffix();
        JsonNode created = body(call(post("/api/v1/platform/tenants"), superAdmin, tenantBody(slug, "GROWTH"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("PROVISIONING"))
                .andExpect(jsonPath("$.data.plan.code").value("GROWTH"))
                .andExpect(jsonPath("$.data.pendingServices.length()").value(SERVICES.size()))
                .andExpect(jsonPath("$.data.entitlements.features", hasItem("PAYMENT_ESEWA")))
                .andExpect(jsonPath("$.data.entitlements.limits.MAX_VENDORS").value(50)));
        UUID id = UUID.fromString(created.get("data").get("id").asString());

        // Every service is told; the first admin's password travels only as a hash.
        String payload = jdbc.sql("select payload::text from outbox_events where event_type = 'tenant.created' and aggregate_id = :id")
                .param("id", id.toString()).query(String.class).single();
        assertThat(payload).doesNotContain("Str0ngPassw0rd").contains("{bcrypt}$2a$");
        assertThat(jdbc.sql("select tenant_id from outbox_events where event_type = 'tenant.created' and aggregate_id = :id")
                .param("id", id.toString()).query(String.class).single()).isEqualTo(id.toString());
        assertThat(jdbc.sql("""
                        select count(*) from outbox_deliveries d join outbox_events e on e.id = d.event_id
                        where e.event_type = 'tenant.created' and e.aggregate_id = :id
                        """).param("id", id.toString()).query(Long.class).single()).isEqualTo((long) SERVICES.size());

        // The marketplace is not usable while services prepare it.
        mvc.perform(get("/api/v1/tenant").header("X-Tenant-Id", id.toString()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TENANT_NOT_READY"));

        // A service can only report for itself.
        ready(id, "auth-service", TenantTestSupport.serviceToken("catalog-service", "internal tenant.provisioning"))
                .andExpect(status().isForbidden());
        ready(id, "billing-service", TenantTestSupport.serviceToken("billing-service", "internal tenant.provisioning"))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("UNKNOWN_SERVICE"));
        for (String service : SERVICES) {
            ready(id, service, TenantTestSupport.serviceToken(service, "internal tenant.provisioning")).andExpect(status().isOk());
        }
        ready(id, "auth-service", TenantTestSupport.serviceToken("auth-service", "internal tenant.provisioning")).andExpect(status().isOk());
        call(get("/api/v1/platform/tenants/" + id), superAdmin, null)
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.pendingServices.length()").value(0));

        // A web address carries the slug; anyone may turn it into the id that every other call sends.
        mvc.perform(get("/api/v1/tenant/by-slug/" + slug))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.id").value(id.toString()));
        mvc.perform(get("/api/v1/tenant/by-slug/no-such-marketplace"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("TENANT_NOT_FOUND"));

        // Its storefront can read what it may do; payments are in the Growth plan.
        mvc.perform(get("/api/v1/tenant").header("X-Tenant-Id", id.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.slug").value(slug))
                .andExpect(jsonPath("$.data.features", hasItem("PAYMENTS")));

        // Resolution for the gateway, by slug.
        call(get("/internal/v1/tenants/resolve?slug=" + slug), TenantTestSupport.serviceToken("gateway-service", "internal tenant.read"), null)
                .andExpect(jsonPath("$.data.tenantId").value(id.toString()));
        call(get("/internal/v1/tenants/resolve?slug=nope-" + suffix()), TenantTestSupport.serviceToken("gateway-service", "internal tenant.read"), null)
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("TENANT_NOT_FOUND"));

        // Every marketplace and its status, for the scheduler; only with tenant.read.
        call(get("/internal/v1/tenants"), TenantTestSupport.serviceToken("scheduler-service", "internal tenant.read"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.tenantId == '" + id + "')].slug").value(hasItem(slug)))
                .andExpect(jsonPath("$.data[?(@.tenantId == '" + id + "')].status").value(hasItem("ACTIVE")));
        call(get("/internal/v1/tenants"), TenantTestSupport.serviceToken("scheduler-service", "internal"), null)
                .andExpect(status().isForbidden());
    }

    @Test
    void switchingOffPaymentsSwitchesOffEveryPaymentMethodAndEveryChangeIsAnnounced() throws Exception {
        UUID id = activeTenant("GROWTH");
        long before = version(id);
        call(put("/api/v1/platform/tenants/" + id + "/features/PAYMENTS"), superAdmin,
                Map.of("enabled", false, "reason", "Collects cash only for now"))
                .andExpect(jsonPath("$.data.entitlements.features", not(hasItem("PAYMENTS"))))
                .andExpect(jsonPath("$.data.entitlements.features", not(hasItem("PAYMENT_ESEWA"))))
                .andExpect(jsonPath("$.data.entitlements.features", hasItem("CASH_ON_DELIVERY")))
                .andExpect(jsonPath("$.data.overrides[0].name").value("PAYMENTS"));
        assertThat(version(id)).isEqualTo(before + 1);
        assertThat(jdbc.sql("""
                        select count(*) from outbox_events where event_type = 'tenant.entitlements-changed' and aggregate_id = :id
                          and (payload ->> 'version')::bigint = :v
                        """).param("id", id.toString()).param("v", before + 1).query(Long.class).single()).isEqualTo(1);

        // Fonepay is not in Growth; turning it on alone does nothing while payments are off.
        call(put("/api/v1/platform/tenants/" + id + "/features/PAYMENT_FONEPAY"), superAdmin,
                Map.of("enabled", true, "reason", "Pilot for Fonepay QR"))
                .andExpect(jsonPath("$.data.entitlements.features", not(hasItem("PAYMENT_FONEPAY"))));
        call(delete("/api/v1/platform/tenants/" + id + "/features/PAYMENTS"), superAdmin, null)
                .andExpect(jsonPath("$.data.entitlements.features", hasItem("PAYMENT_FONEPAY")));

        // A limit can be raised for one marketplace, or lifted; a temporary override runs out by itself.
        call(put("/api/v1/platform/tenants/" + id + "/limits/MAX_PRODUCTS"), superAdmin, limitBody(null, Instant.now().plusSeconds(3600)))
                .andExpect(jsonPath("$.data.entitlements.limits.MAX_PRODUCTS").doesNotExist());
        jdbc.sql("update tenant_limit_overrides set expires_at = now() - interval '1 second' where tenant_id = :id").param("id", id).update();
        long beforeExpiry = version(id);
        admin.expireOverrides();
        assertThat(version(id)).isEqualTo(beforeExpiry + 1);
        call(get("/api/v1/platform/tenants/" + id), superAdmin, null).andExpect(jsonPath("$.data.entitlements.limits.MAX_PRODUCTS").value(5000));

        // Downgrade to Starter: no online payments, one store.
        call(post("/api/v1/platform/tenants/" + id + "/plan"), superAdmin, Map.of("planCode", "STARTER", "reason", "Downgraded at renewal"))
                .andExpect(jsonPath("$.data.entitlements.features", not(hasItem("PAYMENTS"))))
                .andExpect(jsonPath("$.data.entitlements.limits.MAX_VENDORS").value(1));
    }

    @Test
    void planChangesReachEveryMarketplaceOnThePlan() throws Exception {
        String code = "P" + suffix().toUpperCase();
        JsonNode plan = body(call(post("/api/v1/platform/plans"), superAdmin, Map.of("code", code, "name", "Test plan", "monthlyPrice", 100,
                "active", true, "features", List.of("CASH_ON_DELIVERY"), "limits", Map.of("MAX_PRODUCTS", 10)))
                .andExpect(status().isCreated()));
        call(post("/api/v1/platform/plans"), superAdmin, Map.of("code", code, "name", "Again", "monthlyPrice", 1, "active", true,
                "features", List.of(), "limits", Map.of())).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLAN_CODE_TAKEN"));
        UUID a = activeTenant(code);
        UUID b = activeTenant(code);
        long va = version(a);
        long vb = version(b);
        call(put("/api/v1/platform/plans/" + plan.get("data").get("id").asString()), superAdmin, Map.of("code", code, "name", "Test plan",
                "monthlyPrice", 100, "active", false, "features", List.of("CASH_ON_DELIVERY", "COUPONS"), "limits", Map.of()))
                .andExpect(jsonPath("$.data.tenantCount").value(2));
        assertThat(version(a)).isEqualTo(va + 1);
        assertThat(version(b)).isEqualTo(vb + 1);
        call(get("/api/v1/platform/tenants/" + a), superAdmin, null).andExpect(jsonPath("$.data.entitlements.features", hasItem("COUPONS")));
        // A retired plan cannot be chosen for a new marketplace.
        call(post("/api/v1/platform/tenants"), superAdmin, tenantBody("late-" + suffix(), code))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("PLAN_NOT_ACTIVE"));
    }

    @Test
    void theSuperAdminSetsEachMarketplacesBusinessRulesWithinTheirBounds() throws Exception {
        // The catalogue says what can be set and within which bounds.
        call(get("/api/v1/platform/catalogue"), superAdmin, null)
                .andExpect(jsonPath("$.data.settings[?(@.setting == 'ORDER_PAYMENT_WINDOW')].min").value("PT15M"))
                .andExpect(jsonPath("$.data.settings[?(@.setting == 'ORDER_PAYMENT_WINDOW')].defaultValue").value("PT24H"));

        // A plan carries its own values, in canonical form; a bad one is refused with the reason, field by field.
        String code = "S" + suffix().toUpperCase();
        call(post("/api/v1/platform/plans"), superAdmin, Map.of("code", code, "name", "Quick pay", "monthlyPrice", 10, "active", true,
                "features", List.of("CASH_ON_DELIVERY"), "limits", Map.of(), "settings", Map.of("ORDER_PAYMENT_WINDOW", "P8D")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("settings.ORDER_PAYMENT_WINDOW"))
                .andExpect(jsonPath("$.errors[0].message").value(org.hamcrest.Matchers.containsString("between PT15M and P6D")));
        call(post("/api/v1/platform/plans"), superAdmin, Map.of("code", code, "name", "Quick pay", "monthlyPrice", 10, "active", true,
                "features", List.of("CASH_ON_DELIVERY"), "limits", Map.of(), "settings", Map.of("ORDER_PAYMENT_WINDOW", "pt120m",
                        "ORDER_DELIVERY_CHARGE", "250")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.settings.ORDER_PAYMENT_WINDOW").value("PT2H"))
                .andExpect(jsonPath("$.data.settings.ORDER_DELIVERY_CHARGE").value("250.00"));
        UUID tenant = activeTenant(code);
        String path = "/api/v1/platform/tenants/" + tenant + "/settings/";
        call(get("/api/v1/platform/tenants/" + tenant), superAdmin, null)
                .andExpect(jsonPath("$.data.entitlements.settings.ORDER_PAYMENT_WINDOW").value("PT2H"))
                .andExpect(jsonPath("$.data.entitlements.settings.ORDER_ACCEPTANCE_WINDOW").value("PT24H"))
                .andExpect(jsonPath("$.data.entitlements.settings.TIME_ZONE").value("Asia/Kathmandu"));

        // One marketplace gets its own value, for a while; every service is told (version + 1).
        long before = version(tenant);
        call(put(path + "ORDER_DELIVERY_CHARGE"), superAdmin, Map.of("value", "0", "reason", "Free delivery festival",
                "expiresAt", Instant.now().plusSeconds(3600).toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.entitlements.settings.ORDER_DELIVERY_CHARGE").value("0.00"))
                .andExpect(jsonPath("$.data.overrides[?(@.kind == 'SETTING')].name").value(hasItem("ORDER_DELIVERY_CHARGE")));
        assertThat(version(tenant)).isEqualTo(before + 1);
        call(get("/internal/v1/tenants/" + tenant + "/entitlements"), TenantTestSupport.serviceToken("order-service", "internal tenant.read"), null)
                .andExpect(jsonPath("$.data.settings.ORDER_DELIVERY_CHARGE").value("0.00"))
                .andExpect(jsonPath("$.data.settings.ORDER_PAYMENT_WINDOW").value("PT2H"));
        // Out of bounds, the wrong type, an unknown setting: refused, nothing changes.
        call(put(path + "ORDER_ACCEPTANCE_WINDOW"), superAdmin, Map.of("value", "PT10M", "reason", "Too short to be fair"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("value"));
        call(put(path + "TIME_ZONE"), superAdmin, Map.of("value", "Kathmandu", "reason", "Typo in the zone"))
                .andExpect(status().isBadRequest());
        call(put(path + "NO_SUCH_SETTING"), superAdmin, Map.of("value", "1", "reason", "Does not exist"))
                .andExpect(status().isBadRequest());
        assertThat(version(tenant)).isEqualTo(before + 1);

        // When the override runs out, the plan's value applies again.
        jdbc.sql("update tenant_setting_overrides set expires_at = now() - interval '1 second' where tenant_id = :t").param("t", tenant).update();
        admin.expireOverrides();
        call(get("/api/v1/platform/tenants/" + tenant), superAdmin, null)
                .andExpect(jsonPath("$.data.entitlements.settings.ORDER_DELIVERY_CHARGE").value("250.00"));
        call(put(path + "ORDER_PAYMENT_WINDOW"), superAdmin, Map.of("value", "PT45M", "reason", "Testing quick payment"));
        call(delete(path + "ORDER_PAYMENT_WINDOW"), superAdmin, null)
                .andExpect(jsonPath("$.data.entitlements.settings.ORDER_PAYMENT_WINDOW").value("PT2H"));
        // Only the super-admin sets them.
        call(put(path + "ORDER_DELIVERY_CHARGE"), TenantTestSupport.userToken(UUID.randomUUID(), tenant.toString(), Role.ADMIN),
                Map.of("value", "0", "reason", "I would like free delivery")).andExpect(status().isForbidden());
    }

    @Test
    void statusRulesAndAddressRules() throws Exception {
        UUID id = activeTenant("STARTER");
        String path = "/api/v1/platform/tenants/" + id;
        call(post(path + "/suspend"), superAdmin, Map.of("reason", "Terms of service breach")).andExpect(jsonPath("$.data.status").value("SUSPENDED"));
        mvc.perform(get("/api/v1/tenant").header("X-Tenant-Id", id.toString()))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("TENANT_SUSPENDED"));
        call(post(path + "/overdue"), superAdmin, Map.of("reason", "Invoice unpaid"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_TENANT_TRANSITION"));
        call(post(path + "/reinstate"), superAdmin, Map.of("reason", "Breach resolved")).andExpect(jsonPath("$.data.status").value("ACTIVE"));
        call(post(path + "/terminate"), superAdmin, Map.of("reason", "Closed by owner")).andExpect(jsonPath("$.data.status").value("TERMINATED"));
        call(post(path + "/reinstate"), superAdmin, Map.of("reason", "Changed mind")).andExpect(status().isConflict());
        assertThat(jdbc.sql("select count(*) from tenant_status_history where tenant_id = :id").param("id", id).query(Long.class).single())
                .isEqualTo(5);
        assertThatThrownBy(() -> jdbc.sql("delete from tenant_status_history").update()).hasMessageContaining("append-only");

        call(post("/api/v1/platform/tenants"), superAdmin, tenantBody("admin", "STARTER"))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("SLUG_RESERVED"));
        call(post("/api/v1/platform/tenants"), superAdmin, tenantBody("Bad Slug!", "STARTER"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("slug"));
        String slug = "dup-" + suffix();
        call(post("/api/v1/platform/tenants"), superAdmin, tenantBody(slug, "STARTER")).andExpect(status().isCreated());
        call(post("/api/v1/platform/tenants"), superAdmin, tenantBody(slug, "STARTER"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SLUG_TAKEN"));
        // Custom domains need the plan feature.
        UUID starter = activeTenant("STARTER");
        call(post("/api/v1/platform/tenants/" + starter + "/domains"), superAdmin, Map.of("host", "shop.example.com"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FEATURE_NOT_IN_PLAN"));
    }

    @Test
    void onlyThePlatformSuperAdminManagesMarketplaces() throws Exception {
        UUID tenant = activeTenant("STARTER");
        // A marketplace's own admin, even with a forged role, is signed in to a marketplace, not the platform.
        String marketplaceAdmin = TenantTestSupport.userToken(UUID.randomUUID(), tenant.toString(), Role.ADMIN, Role.SUPER_ADMIN);
        call(get("/api/v1/platform/tenants"), marketplaceAdmin, null).andExpect(status().isForbidden());
        call(get("/api/v1/platform/tenants"), TenantTestSupport.userToken(UUID.randomUUID(), Role.ADMIN), null).andExpect(status().isForbidden());
        call(get("/api/v1/platform/tenants?q=%25"), superAdmin, null).andExpect(status().isOk());
        // Sending another marketplace's header with a marketplace token is refused outright.
        mvc.perform(get("/api/v1/tenant").header("X-Tenant-Id", UUID.randomUUID().toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + marketplaceAdmin))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("TENANT_MISMATCH"));
        call(get("/internal/v1/tenants/" + tenant + "/entitlements"), TenantTestSupport.serviceToken("order-service", "internal"), null)
                .andExpect(status().isForbidden());
    }

    // ---- helpers ------------------------------------------------------------------------------------------

    private UUID activeTenant(String plan) throws Exception {
        UUID id = UUID.fromString(body(call(post("/api/v1/platform/tenants"), superAdmin, tenantBody("t-" + suffix(), plan))
                .andExpect(status().isCreated())).get("data").get("id").asString());
        for (String service : SERVICES) {
            admin.serviceReady(id, service);
        }
        return id;
    }

    private Map<String, Object> tenantBody(String slug, String plan) {
        return Map.of("slug", slug, "planCode", plan,
                "profile", Map.of("name", "Himal Bazaar", "legalName", "Himal Bazaar Pvt Ltd", "contactEmail", "owner@himal.example",
                        "contactPhone", "+9779812345678"),
                "admin", Map.of("email", "admin@himal.example", "fullName", "Sita Admin", "phone", "+9779812345678",
                        "password", "Str0ngPassw0rd"),
                "database", Map.of("username", slug.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]", "_") + "_owner"));
    }

    private Map<String, Object> limitBody(Long limit, Instant expiresAt) {
        Map<String, Object> body = new HashMap<>(Map.of("reason", "Holiday season extension"));
        body.put("limit", limit);
        body.put("expiresAt", expiresAt.toString());
        return body;
    }

    private long version(UUID id) {
        return jdbc.sql("select entitlements_version from tenants where id = :id").param("id", id).query(Long.class).single();
    }

    private ResultActions ready(UUID id, String service, String token) throws Exception {
        return call(post("/internal/v1/tenants/" + id + "/services/" + service + "/ready"), token, null);
    }

    private ResultActions call(MockHttpServletRequestBuilder request, String token, Object body) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(request);
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private static String suffix() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
