package com.multivendor.marketplace.auth;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultMatcher;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(AuthTestSupport.class)
class AuthApiIntegrationTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    JsonMapper json;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    com.multivendor.marketplace.auth.token.TokenIssuer tokenIssuer;

    // ---- envelope -----------------------------------------------------------------------------------

    /** Every response, whatever its outcome, has exactly the same top-level fields. */
    static ResultMatcher envelope(boolean success, String code) {
        return result -> {
            JsonNode body = new JsonMapper().readTree(result.getResponse().getContentAsString());
            assertThat(body.propertyNames()).containsExactly("status", "code", "message", "data", "errors", "timestamp", "traceId");
            assertThat(body.get("status").asBoolean()).isEqualTo(success);
            assertThat(body.get("code").asString()).isEqualTo(code);
            assertThat(body.get("traceId").asString()).isNotBlank();
            assertThat(result.getResponse().getHeader("X-Request-Id")).isEqualTo(body.get("traceId").asString());
            if (!success) {
                assertThat(body.get("data").isNull()).isTrue();
            }
        };
    }

    @Test
    void aNewMarketplaceIsSetUpWhenTenantServiceAnnouncesIt() throws Exception {
        com.multivendor.marketplace.shared.test.TenantProvisioningCheck.newMarketplaceIsSetUp(mvc, jdbc,
                tokenIssuer.issueServiceToken("tenant-service", java.util.List.of("internal", "events.deliver")).value(), "users");
    }

    @Test
    void registrationSucceedsAndReturnsTokensInTheEnvelope() throws Exception {
        String email = uniqueEmail();
        post("/api/v1/auth/register", register(email, uniquePhone()), null)
                .andExpect(status().isCreated())
                .andExpect(envelope(true, "SUCCESS"))
                .andExpect(jsonPath("$.errors").value(nullValue()))
                .andExpect(jsonPath("$.data.accessToken").value(notNullValue()))
                .andExpect(jsonPath("$.data.refreshToken").value(notNullValue()))
                .andExpect(jsonPath("$.data.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.data.user.email").value(email))
                .andExpect(jsonPath("$.data.user.roles").value(hasItem("CUSTOMER")))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
    }

    @Test
    void duplicateEmailIsRejectedIgnoringCase() throws Exception {
        String email = uniqueEmail();
        post("/api/v1/auth/register", register(email, uniquePhone()), null).andExpect(status().isCreated());
        post("/api/v1/auth/register", register(email.toUpperCase(), uniquePhone()), null)
                .andExpect(status().isConflict())
                .andExpect(envelope(false, "EMAIL_ALREADY_REGISTERED"));
    }

    @Test
    void validationErrorsListEveryInvalidField() throws Exception {
        post("/api/v1/auth/register", Map.of("email", "not-an-email", "phone", "12", "fullName", "", "password", "short"), null)
                .andExpect(status().isBadRequest())
                .andExpect(envelope(false, "VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[*].field").value(hasItem("email")))
                .andExpect(jsonPath("$.errors[*].field").value(hasItem("phone")))
                .andExpect(jsonPath("$.errors[*].field").value(hasItem("fullName")))
                .andExpect(jsonPath("$.errors[*].field").value(hasItem("password")));
    }

    @Test
    void malformedJsonAndWrongTypesUseTheSameEnvelope() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"email\": "))
                .andExpect(status().isBadRequest())
                .andExpect(envelope(false, "MALFORMED_REQUEST"));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/auth/login")
                        .contentType(MediaType.TEXT_PLAIN).content("hello"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(envelope(false, "UNSUPPORTED_MEDIA_TYPE"));
    }

    @Test
    void unknownRoutesAndMethodsUseTheSameEnvelope() throws Exception {
        String admin = login(AuthTestSupport.ADMIN_EMAIL, AuthTestSupport.ADMIN_PASSWORD).get("accessToken").asString();
        mvc.perform(get("/api/v1/nothing-here").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(status().isNotFound())
                .andExpect(envelope(false, "NOT_FOUND"));
        // Anonymous callers are refused before routing, so they cannot discover which methods exist...
        mvc.perform(get("/api/v1/auth/login"))
                .andExpect(status().isUnauthorized())
                .andExpect(envelope(false, "UNAUTHORIZED"));
        // ...authenticated callers get the precise answer.
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/v1/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(envelope(false, "METHOD_NOT_ALLOWED"))
                .andExpect(header().exists(HttpHeaders.ALLOW));
    }

    @Test
    void oversizedBodiesAreRejected() throws Exception {
        String huge = "x".repeat(70 * 1024);
        post("/api/v1/auth/login", Map.of("email", huge, "password", "x"), null)
                .andExpect(status().isContentTooLarge())
                .andExpect(envelope(false, "PAYLOAD_TOO_LARGE"));
    }

    // ---- sign-in ------------------------------------------------------------------------------------

    @Test
    void unknownEmailAndWrongPasswordGiveTheSameAnswer() throws Exception {
        String email = uniqueEmail();
        post("/api/v1/auth/register", register(email, uniquePhone()), null).andExpect(status().isCreated());

        post("/api/v1/auth/login", Map.of("email", "nobody-" + email, "password", "Whatever123"), null)
                .andExpect(status().isUnauthorized())
                .andExpect(envelope(false, "INVALID_CREDENTIALS"));
        post("/api/v1/auth/login", Map.of("email", email, "password", "Wrong-pass-123"), null)
                .andExpect(status().isUnauthorized())
                .andExpect(envelope(false, "INVALID_CREDENTIALS"));
    }

    @Test
    void accountLocksAfterRepeatedFailuresEvenWithTheRightPassword() throws Exception {
        String email = uniqueEmail();
        post("/api/v1/auth/register", register(email, uniquePhone()), null).andExpect(status().isCreated());
        for (int i = 0; i < 5; i++) {
            post("/api/v1/auth/login", Map.of("email", email, "password", "Wrong-pass-123"), null)
                    .andExpect(status().isUnauthorized());
        }
        post("/api/v1/auth/login", Map.of("email", email, "password", PASSWORD), null)
                .andExpect(status().isTooManyRequests())
                .andExpect(envelope(false, "ACCOUNT_TEMPORARILY_LOCKED"));
        Integer failures = jdbc.sql("select count(*) from audit_log where entity_id = (select id::text from users where email = ?) and action like 'LOGIN_%'")
                .param(email).query(Integer.class).single();
        assertThat(failures).isEqualTo(5);
    }

    // ---- tokens -------------------------------------------------------------------------------------

    @Test
    void protectedEndpointsNeedAValidUserToken() throws Exception {
        mvc.perform(get("/api/v1/users/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(envelope(false, "UNAUTHORIZED"));
        mvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer not.a.jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(envelope(false, "UNAUTHORIZED"));

        JsonNode session = registerAndGetSession();
        mvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + session.get("accessToken").asString()))
                .andExpect(status().isOk())
                .andExpect(envelope(true, "SUCCESS"))
                .andExpect(jsonPath("$.data.id").value(session.get("user").get("id").asString()));
    }

    @Test
    void refreshRotatesAndReuseRevokesTheWholeSession() throws Exception {
        JsonNode session = registerAndGetSession();
        String first = session.get("refreshToken").asString();

        JsonNode rotated = data(post("/api/v1/auth/refresh", Map.of("refreshToken", first), null)
                .andExpect(status().isOk()).andExpect(envelope(true, "SUCCESS")));
        String second = rotated.get("refreshToken").asString();
        assertThat(second).isNotEqualTo(first);

        // The old token is presented again: treated as theft.
        post("/api/v1/auth/refresh", Map.of("refreshToken", first), null)
                .andExpect(status().isUnauthorized())
                .andExpect(envelope(false, "INVALID_REFRESH_TOKEN"));
        // ...and the legitimate successor is now revoked too.
        post("/api/v1/auth/refresh", Map.of("refreshToken", second), null)
                .andExpect(status().isUnauthorized())
                .andExpect(envelope(false, "INVALID_REFRESH_TOKEN"));
    }

    @Test
    void logoutEndsTheSession() throws Exception {
        JsonNode session = registerAndGetSession();
        String refresh = session.get("refreshToken").asString();
        post("/api/v1/auth/logout", Map.of("refreshToken", refresh), null).andExpect(status().isOk()).andExpect(envelope(true, "SUCCESS"));
        post("/api/v1/auth/refresh", Map.of("refreshToken", refresh), null).andExpect(status().isUnauthorized());
        // Unknown tokens get the same success answer, so logout cannot be used to probe tokens.
        post("/api/v1/auth/logout", Map.of("refreshToken", "unknown-token"), null).andExpect(status().isOk());
    }

    @Test
    void changingPasswordSignsOutOtherSessions() throws Exception {
        JsonNode session = registerAndGetSession();
        String access = session.get("accessToken").asString();
        String email = session.get("user").get("email").asString();
        post("/api/v1/users/me/password", Map.of("currentPassword", "nope-nope-1", "newPassword", "Brand-new-pass-9"), access)
                .andExpect(status().isUnprocessableContent())
                .andExpect(envelope(false, "CURRENT_PASSWORD_INCORRECT"));
        post("/api/v1/users/me/password", Map.of("currentPassword", PASSWORD, "newPassword", "Brand-new-pass-9"), access)
                .andExpect(status().isOk());
        post("/api/v1/auth/refresh", Map.of("refreshToken", session.get("refreshToken").asString()), null)
                .andExpect(status().isUnauthorized());
        login(email, "Brand-new-pass-9");
    }

    @Test
    void profileUpdateValidatesInput() throws Exception {
        String access = registerAndGetSession().get("accessToken").asString();
        mvc.perform(patch("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("fullName", "Sita Sharma", "phone", uniquePhone()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fullName").value("Sita Sharma"));
    }

    // ---- administration -----------------------------------------------------------------------------

    @Test
    void adminEndpointsAreForAdminsOnly() throws Exception {
        String customer = registerAndGetSession().get("accessToken").asString();
        mvc.perform(get("/api/v1/admin/users").header(HttpHeaders.AUTHORIZATION, "Bearer " + customer))
                .andExpect(status().isForbidden())
                .andExpect(envelope(false, "FORBIDDEN"));

        JsonNode admin = login(AuthTestSupport.ADMIN_EMAIL, AuthTestSupport.ADMIN_PASSWORD);
        mvc.perform(get("/api/v1/admin/users").param("role", "ADMIN").param("sort", "email,asc")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.get("accessToken").asString()))
                .andExpect(status().isOk())
                .andExpect(envelope(true, "SUCCESS"))
                .andExpect(jsonPath("$.data.content[*].email").value(hasItem(AuthTestSupport.ADMIN_EMAIL)));
        mvc.perform(get("/api/v1/admin/users").param("sort", "passwordHash,asc")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin.get("accessToken").asString()))
                .andExpect(status().isBadRequest())
                .andExpect(envelope(false, "VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("sort"));
    }

    @Test
    void adminCreatesStaffButCannotAssignVendorRolesOrChangeThemselves() throws Exception {
        JsonNode admin = login(AuthTestSupport.ADMIN_EMAIL, AuthTestSupport.ADMIN_PASSWORD);
        String token = admin.get("accessToken").asString();
        String adminId = admin.get("user").get("id").asString();

        post("/api/v1/admin/users", Map.of("email", uniqueEmail(), "fullName", "Ram Finance", "password", PASSWORD,
                "roles", new String[]{"FINANCE"}), token)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.roles[0]").value("FINANCE"));
        post("/api/v1/admin/users", Map.of("email", uniqueEmail(), "fullName", "Fake Vendor", "password", PASSWORD,
                "roles", new String[]{"VENDOR_OWNER"}), token)
                .andExpect(status().isUnprocessableContent())
                .andExpect(envelope(false, "ROLE_NOT_ASSIGNABLE"));
        mvc.perform(patch("/api/v1/admin/users/" + adminId + "/status").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("status", "DISABLED", "reason", "test"))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(envelope(false, "SELF_MODIFICATION_FORBIDDEN"));
    }

    @Test
    void disablingAUserEndsTheirSessionsAndBlocksSignIn() throws Exception {
        JsonNode session = registerAndGetSession();
        String userId = session.get("user").get("id").asString();
        String adminToken = login(AuthTestSupport.ADMIN_EMAIL, AuthTestSupport.ADMIN_PASSWORD).get("accessToken").asString();
        mvc.perform(patch("/api/v1/admin/users/" + userId + "/status").header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("status", "DISABLED", "reason", "fraud check"))))
                .andExpect(status().isOk());
        post("/api/v1/auth/refresh", Map.of("refreshToken", session.get("refreshToken").asString()), null)
                .andExpect(status().isUnauthorized());
        post("/api/v1/auth/login", Map.of("email", session.get("user").get("email").asString(), "password", PASSWORD), null)
                .andExpect(status().isForbidden())
                .andExpect(envelope(false, "ACCOUNT_DISABLED"));
    }

    // ---- service-to-service -------------------------------------------------------------------------

    @Test
    void servicesAuthenticateWithClientCredentialsAndNeedScopes() throws Exception {
        post("/internal/v1/auth/service-token", Map.of("clientId", "vendor-service", "clientSecret", "wrong-secret"), null)
                .andExpect(status().isUnauthorized())
                .andExpect(envelope(false, "INVALID_CLIENT_CREDENTIALS"));

        String serviceToken = data(post("/internal/v1/auth/service-token",
                Map.of("clientId", "vendor-service", "clientSecret", AuthTestSupport.VENDOR_CLIENT_SECRET), null)
                .andExpect(status().isOk()).andExpect(envelope(true, "SUCCESS"))).get("accessToken").asString();

        JsonNode session = registerAndGetSession();
        String userId = session.get("user").get("id").asString();

        mvc.perform(get("/internal/v1/users/" + userId).header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(userId));
        post("/internal/v1/users/" + userId + "/roles", Map.of("role", "VENDOR_OWNER"), serviceToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.roles").value(hasItem("VENDOR_OWNER")));
        post("/internal/v1/users/" + userId + "/roles", Map.of("role", "ADMIN"), serviceToken)
                .andExpect(status().isUnprocessableContent())
                .andExpect(envelope(false, "ROLE_NOT_ASSIGNABLE"));

        // A user token can never reach internal endpoints, and a service token cannot use the public API.
        mvc.perform(get("/internal/v1/users/" + userId).header(HttpHeaders.AUTHORIZATION, "Bearer " + session.get("accessToken").asString()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void jwksPublishesOnlyThePublicKey() throws Exception {
        mvc.perform(get("/.well-known/jwks.json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.keys[0].kty").value("RSA"))
                .andExpect(jsonPath("$.keys[0].kid").value(notNullValue()))
                .andExpect(jsonPath("$.keys[0].d").doesNotExist())
                .andExpect(jsonPath("$.keys[0].p").doesNotExist());
    }

    @Test
    void auditLogIsAppendOnly() {
        assertThatThrownBy(() -> jdbc.sql("delete from audit_log").update()).hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.sql("update audit_log set actor = 'x'").update()).hasMessageContaining("append-only");
    }

    @Test
    void signInActivityIsRecordedForDeviceServiceWithoutLeakingEmails() throws Exception {
        String email = uniqueEmail();
        post("/api/v1/auth/register", register(email, uniquePhone()), null).andExpect(status().isCreated());
        var phone = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", PASSWORD)))
                .header("X-Device-Id", "phone-0001-abcd").header("X-Device-Name", "Sita's Pixel 8")
                .header("X-Client-Platform", "Android").header("X-App-Version", "1.4.2").header("User-Agent", "HimalBazaar/1.4.2");
        String userId = data(mvc.perform(phone).andExpect(status().isOk())).get("user").get("id").asString();

        JsonNode signedIn = json.readTree(jdbc.sql("""
                        select e.payload::text from outbox_events e join outbox_deliveries d on d.event_id = e.id
                        where e.event_type = 'auth.signed-in' and d.subscriber = 'device-service' and e.aggregate_id = :id
                          and e.payload ->> 'method' = 'PASSWORD'
                        """).param("id", userId).query(String.class).single());
        assertThat(signedIn.get("deviceId").asString()).isEqualTo("phone-0001-abcd");
        assertThat(signedIn.get("platform").asString()).isEqualTo("android");
        assertThat(signedIn.get("deviceName").asString()).isEqualTo("Sita's Pixel 8");

        // Failed sign-ins are recorded too; for unknown accounts, without the attempted email.
        String ghost = uniqueEmail();
        post("/api/v1/auth/login", Map.of("email", ghost, "password", "Wrong-pass-123"), null).andExpect(status().isUnauthorized());
        assertThat(jdbc.sql("select count(*) from outbox_events where event_type = 'auth.sign-in-failed' and payload::text like :email")
                .param("email", "%" + ghost + "%").query(Long.class).single()).isZero();
        assertThat(jdbc.sql("select count(*) from outbox_events where event_type = 'auth.sign-in-failed' and aggregate_id = 'unknown'")
                .query(Long.class).single()).isPositive();

        // Invalid device headers are ignored, not fatal.
        var bad = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", PASSWORD)))
                .header("X-Device-Id", "<script>").header("X-Client-Platform", "toaster");
        mvc.perform(bad).andExpect(status().isOk());
    }

    @Test
    void oneDeviceCanBeSignedOutAlone() throws Exception {
        String email = uniqueEmail();
        post("/api/v1/auth/register", register(email, uniquePhone()), null).andExpect(status().isCreated());
        JsonNode laptop = data(mvc.perform(loginFrom(email, "laptop-0001-abcd")).andExpect(status().isOk()));
        JsonNode phone = data(mvc.perform(loginFrom(email, "phone-0002-abcd")).andExpect(status().isOk()));
        String userId = laptop.get("user").get("id").asString();

        String deviceService = data(post("/internal/v1/auth/service-token",
                Map.of("clientId", "device-service", "clientSecret", "test-device-service-secret-0123456789abcdef0"), null)
                .andExpect(status().isOk())).get("accessToken").asString();
        post("/internal/v1/users/" + userId + "/devices/phone-0002-abcd/sign-out", Map.of(), deviceService)
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.sessionsEnded").value(1));

        post("/api/v1/auth/refresh", Map.of("refreshToken", phone.get("refreshToken").asString()), null)
                .andExpect(status().isUnauthorized());
        post("/api/v1/auth/refresh", Map.of("refreshToken", laptop.get("refreshToken").asString()), null)
                .andExpect(status().isOk());

        // Other services cannot end sessions.
        String vendorService = data(post("/internal/v1/auth/service-token",
                Map.of("clientId", "vendor-service", "clientSecret", AuthTestSupport.VENDOR_CLIENT_SECRET), null)).get("accessToken").asString();
        post("/internal/v1/users/" + userId + "/devices/laptop-0001-abcd/sign-out", Map.of(), vendorService)
                .andExpect(status().isForbidden());
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder loginFrom(String email, String deviceId) {
        return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", PASSWORD)))
                .header("X-Device-Id", deviceId);
    }

    // ---- helpers ------------------------------------------------------------------------------------

    static final String PASSWORD = "Sita-pass-2026";

    private ResultActions post(String url, Object body, String bearer) throws Exception {
        var request = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(url)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body));
        if (bearer != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + bearer);
        }
        return mvc.perform(request);
    }

    private JsonNode data(ResultActions actions) throws Exception {
        return json.readTree(actions.andReturn().getResponse().getContentAsString()).get("data");
    }

    private JsonNode registerAndGetSession() throws Exception {
        return data(post("/api/v1/auth/register", register(uniqueEmail(), uniquePhone()), null).andExpect(status().isCreated()));
    }

    private JsonNode login(String email, String password) throws Exception {
        return data(post("/api/v1/auth/login", Map.of("email", email, "password", password), null).andExpect(status().isOk()));
    }

    private static Map<String, String> register(String email, String phone) {
        return Map.of("email", email, "phone", phone, "fullName", "Sita Customer", "password", PASSWORD);
    }

    private static String uniqueEmail() {
        return "user-" + UUID.randomUUID() + "@example.com";
    }

    private static String uniquePhone() {
        return "+97798" + String.format("%08d", (long) (Math.random() * 100_000_000L));
    }
}
