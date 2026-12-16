package com.multivendor.marketplace.auth;

import com.multivendor.marketplace.auth.user.FirstAdminInitializer;
import com.multivendor.marketplace.shared.kernel.tenant.TenantContext;
import com.multivendor.marketplace.shared.kernel.tenant.TenantStatus;
import com.multivendor.marketplace.shared.test.TestTenant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Accounts belong to one marketplace, or to the platform; sign-ins never cross between them. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(AuthTestSupport.class)
class AuthTenancyIntegrationTest {

    static final String PASSWORD = "Str0ng-Passw0rd";

    @Autowired
    MockMvc mvc;
    @Autowired
    JsonMapper json;
    @Autowired
    JwtDecoder jwtDecoder;
    @Autowired
    FirstAdminInitializer firstAdmin;
    @Autowired
    PlatformTransactionManager tm;
    @Autowired
    com.multivendor.marketplace.shared.persistence.tenant.MarketplaceRegistry schemas;
    @Autowired
    TestTenant tenants;

    @Test
    void theSuperAdminSignsInOnlyAtThePlatformLevel() throws Exception {
        JsonNode platform = data(send(post("/api/v1/auth/login"), "platform", null,
                Map.of("email", AuthTestSupport.SUPER_ADMIN_EMAIL, "password", AuthTestSupport.SUPER_ADMIN_PASSWORD)).andExpect(status().isOk()));
        var token = jwtDecoder.decode(platform.get("accessToken").asString());
        assertThat(token.getClaimAsString("tid")).isEqualTo("platform");
        assertThat(token.getClaimAsStringList("roles")).containsExactly("SUPER_ADMIN");

        // Not an account of any marketplace.
        send(post("/api/v1/auth/login"), TestTenant.KEY, null,
                Map.of("email", AuthTestSupport.SUPER_ADMIN_EMAIL, "password", AuthTestSupport.SUPER_ADMIN_PASSWORD))
                .andExpect(status().isUnauthorized());
        // Nobody can sign up at the platform level.
        send(post("/api/v1/auth/register"), "platform", null, Map.of("email", "x-" + UUID.randomUUID() + "@example.com",
                "phone", "+9779811111111", "fullName", "Intruder", "password", PASSWORD)).andExpect(status().isForbidden());
        // The platform token cannot be used inside a marketplace.
        send(get("/api/v1/users/me"), TestTenant.KEY, platform.get("accessToken").asString(), null)
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("TENANT_MISMATCH"));
    }

    @Test
    void theSameEmailIsADifferentAccountInEachMarketplace() throws Exception {
        UUID other = UUID.randomUUID();
        schemas.prepare(other.toString());
        String email = "ram-" + UUID.randomUUID() + "@example.com";
        JsonNode inTest = data(send(post("/api/v1/auth/register"), TestTenant.KEY, null, register(email)).andExpect(status().isCreated()));
        JsonNode inOther = data(send(post("/api/v1/auth/register"), other.toString(), null, register(email)).andExpect(status().isCreated()));
        assertThat(inTest.get("user").get("id").asString()).isNotEqualTo(inOther.get("user").get("id").asString());
        assertThat(jwtDecoder.decode(inOther.get("accessToken").asString()).getClaimAsString("tid")).isEqualTo(other.toString());

        // A token or refresh token from one marketplace means nothing in the other.
        send(get("/api/v1/users/me"), TestTenant.KEY, inOther.get("accessToken").asString(), null)
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("TENANT_MISMATCH"));
        send(post("/api/v1/auth/refresh"), TestTenant.KEY, null, Map.of("refreshToken", inOther.get("refreshToken").asString()))
                .andExpect(status().isUnauthorized());

        // A suspended marketplace refuses its users, without affecting the other.
        tenants.status(other, TenantStatus.SUSPENDED);
        send(post("/api/v1/auth/login"), other.toString(), null, Map.of("email", email, "password", PASSWORD))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("TENANT_SUSPENDED"));
        send(post("/api/v1/auth/login"), TestTenant.KEY, null, Map.of("email", email, "password", PASSWORD)).andExpect(status().isOk());
    }

    @Test
    void aNewMarketplacesFirstAdminArrivesOnlyAsABcryptHash() {
        UUID tenant = UUID.randomUUID();
        schemas.prepare(tenant.toString());
        JsonNode plain = json.valueToTree(Map.of("admin", Map.of("email", "boss@shop.example", "fullName", "Boss", "phone", "+9779812345670",
                "passwordHash", "{noop}Str0ng-Passw0rd")));
        assertThatThrownBy(() -> TenantContext.run(tenant.toString(),
                () -> new TransactionTemplate(tm).executeWithoutResult(s -> firstAdmin.initialize(tenant, plain))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static Map<String, String> register(String email) {
        return Map.of("email", email, "phone", "+97798" + String.format("%08d", (long) (Math.random() * 100_000_000L)),
                "fullName", "Ram Customer", "password", PASSWORD);
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String tenant, String token, Object body) throws Exception {
        request.header(TenantContext.HEADER, tenant);
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(request);
    }

    private JsonNode data(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString()).get("data");
    }
}
